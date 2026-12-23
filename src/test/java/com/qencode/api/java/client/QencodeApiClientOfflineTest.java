package com.qencode.api.java.client;

import com.qencode.api.java.client.classes.CustomParams.Format;
import com.qencode.api.java.client.classes.CustomTranscodingParams;
import com.qencode.api.java.client.classes.TranscodingTask;
import com.qencode.api.java.client.classes.TranscodingTaskStatus;
import com.qencode.api.java.client.response.StartEncodeResponse;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Runs the client against a fake server on localhost. Needs no API key and no network.
 */
public class QencodeApiClientOfflineTest {
    private static final String SOURCE = "https://example.com/videos/bbb_30s.mp4";

    private FakeApiServer server;

    @Before
    public void startServer() throws Exception {
        server = new FakeApiServer();
    }

    @After
    public void stopServer() {
        server.stop();
    }

    private QencodeApiClient client() throws Exception {
        return new QencodeApiClient("test-key", server.apiUrl());
    }

    private JSONObject sentQuery() throws Exception {
        String json = server.lastRequest().form.get("query");
        return (JSONObject) ((JSONObject) new JSONParser().parse(json)).get("query");
    }

    @Test
    public void constructorGetsAccessToken() throws Exception {
        QencodeApiClient client = client();

        assertEquals("session-1", client.getAccessToken());
        FakeApiServer.RecordedRequest request = server.lastRequest();
        assertEquals("POST", request.method);
        assertEquals("/v1/access_token", request.path);
        assertEquals("test-key", request.form.get("api_key"));
        assertEquals("Qencode Java API SDK 1.2.0", request.userAgent);
        assertTrue(request.contentType, request.contentType.startsWith("application/x-www-form-urlencoded"));
    }

    @Test
    public void createTaskReturnsTokenAndUploadUrl() throws Exception {
        TranscodingTask task = client().CreateTask();

        assertEquals("session-1", server.lastRequest().form.get("token"));
        assertEquals("task-1", task.getTaskToken());
        assertEquals(server.apiUrl() + "/upload_file", task.getUploadUrl());
    }

    @Test
    public void startSendsProfileJob() throws Exception {
        TranscodingTask task = client().CreateTask();
        task.setUri(SOURCE);
        task.setTranscodingProfiles("profile-1,profile-2");
        task.setStartTime(1.5);
        task.setDuration(10);
        task.setPayload("a&b=c d");
        task.start();

        FakeApiServer.RecordedRequest request = server.lastRequest();
        assertEquals("/v1/start_encode", request.path);
        assertEquals("task-1", request.form.get("task_token"));
        assertEquals(SOURCE, request.form.get("uri"));
        assertEquals("profile-1,profile-2", request.form.get("profiles"));
        assertEquals("1.5000", request.form.get("start_time"));
        assertEquals("10.0000", request.form.get("duration"));
        assertEquals("a&b=c d", request.form.get("payload"));
    }

    @Test
    public void startCustomSendsTypedParams() throws Exception {
        CustomTranscodingParams params = new CustomTranscodingParams();
        params.setSource(SOURCE);
        params.setCallbackUrl("https://example.com/callback");
        Format format = new Format();
        format.setOutput("advanced_hls");
        format.setSegmentDuration(6);
        params.getFormat().add(format);

        TranscodingTask task = client().CreateTask();
        StartEncodeResponse response = task.startCustom(params);

        assertEquals(server.apiUrl() + "/status", response.getStatusUrl());
        assertEquals(server.apiUrl() + "/status", task.getStatusUrl());
        JSONObject query = sentQuery();
        assertEquals(SOURCE, query.get("source"));
        assertEquals("https://example.com/callback", query.get("callback_url"));
        JSONObject sentFormat = (JSONObject) ((JSONArray) query.get("format")).get(0);
        assertEquals("advanced_hls", sentFormat.get("output"));
        assertEquals(6L, sentFormat.get("segment_duration"));
        assertFalse("unset values are left out", sentFormat.containsKey("destination"));
    }

    @Test
    public void startCustomWithJSONKeepsParametersTheLibraryDoesNotKnow() throws Exception {
        client().CreateTask().startCustomWithJSON(
                "{\"query\": {\"source\": \"" + SOURCE + "\", \"encoder_version\": 2, \"new_parameter\": 0}}");

        JSONObject query = sentQuery();
        assertEquals(SOURCE, query.get("source"));
        assertEquals(2L, query.get("encoder_version"));
        assertEquals(0L, query.get("new_parameter"));
    }

    @Test
    public void startCustomWithJSONFileSendsTheFile() throws Exception {
        client().CreateTask().startCustomWithJSONFile(
                "src/test/java/com/qencode/api/java/client/query.json");

        assertEquals("/v1/start_encode2", server.lastRequest().path);
        assertEquals(2L, sentQuery().get("encoder_version"));
    }

    @Test
    public void getStatusReadsStatusAndFollowsStatusUrl() throws Exception {
        TranscodingTask task = client().CreateTask();
        task.startCustomWithJSON("{\"query\": {\"source\": \"" + SOURCE + "\"}}");
        server.reply("/v1/status", 200, "{\"error\": 0, \"statuses\": {\"task-1\": {"
                + "\"status\": \"encoding\", \"percent\": 42.5, \"error\": 0, \"source_size\": \"None\","
                + "\"unknown_field\": 1, \"status_url\": \"" + server.baseUrl() + "/worker/status\"}}}");
        server.reply("/worker/status", 200, "{\"error\": 0, \"statuses\": {\"task-1\": {"
                + "\"status\": \"completed\", \"percent\": 100, \"error\": 0,"
                + "\"videos\": [{\"url\": \"https://example.com/out.mp4\"}]}}}");

        TranscodingTaskStatus first = task.getStatus();
        assertEquals("task-1", server.lastRequest().form.get("task_tokens[]"));
        assertEquals("encoding", first.getStatus());
        assertEquals(42.5f, first.getPercent(), 0.001f);
        assertNull(first.getSourceSize());

        TranscodingTaskStatus second = task.getStatus();
        assertEquals("/worker/status", server.lastRequest().path);
        assertEquals("completed", second.getStatus());
        assertEquals("https://example.com/out.mp4", second.getVideos().get(0).getUrl());
    }

    @Test
    public void apiErrorBecomesQencodeException() throws Exception {
        TranscodingTask task = client().CreateTask();
        server.reply("/v1/start_encode2", 200, "{\"error\": 1, \"message\": \"Bad query\"}");
        try {
            task.startCustomWithJSON("{\"query\": {}}");
            fail("expected QencodeException");
        } catch (QencodeException e) {
            assertEquals("Bad query", e.getMessage());
        }
    }

    @Test
    public void httpErrorBecomesQencodeException() throws Exception {
        QencodeApiClient client = client();
        for (int status : new int[]{400, 500}) {
            server.reply("/v1/create_task", status, "server says no");
            try {
                client.CreateTask();
                fail("expected QencodeException for HTTP " + status);
            } catch (QencodeException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("/v1/create_task"));
            }
        }
    }

    @Test
    public void requestAcceptsSlashesAroundThePath() throws Exception {
        QencodeApiClient client = client();
        server.reply("/v1/custom/method", 200, "{\"error\": 0}");
        for (String path : new String[]{"custom/method", "/custom/method", "custom/method/", "/custom/method/"}) {
            client.Request(path, new HashMap<String, String>());
            assertEquals(path, "/v1/custom/method", server.lastRequest().path);
        }
    }

    @Test
    public void nonAsciiTextInJsonIsReadAsUtf8() throws Exception {
        QencodeApiClient client = client();
        server.reply("/v1/create_task", 200, "{\"error\": 1, \"message\": \"caf\u00e9 \u2713\"}");
        try {
            client.CreateTask();
            fail("expected QencodeException");
        } catch (QencodeException e) {
            assertEquals("caf\u00e9 \u2713", e.getMessage());
        }
    }
}
