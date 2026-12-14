package dev.obdscan.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudLlmTest {
    @Test fun sse_lines() {
        assertNull(CloudLlm.parseSse(": OPENROUTER PROCESSING"))
        assertNull(CloudLlm.parseSse(""))
        assertEquals(SseEvent.Done, CloudLlm.parseSse("data: [DONE]"))
        assertEquals(SseEvent.Text("Hel"),
            CloudLlm.parseSse("""data: {"id":"x","choices":[{"index":0,"delta":{"role":"assistant","content":"Hel"},"finish_reason":null}]}"""))
        assertEquals(SseEvent.Finish("length"),
            CloudLlm.parseSse("""data: {"choices":[{"delta":{"content":""},"finish_reason":"length"}]}"""))
        assertEquals(SseEvent.Failure("Provider returned error"),
            CloudLlm.parseSse("""data: {"error":{"code":502,"message":"Provider returned error"},"choices":[{"delta":{"content":""},"finish_reason":"error"}]}"""))
        // usage chunk at the end: empty delta, no text
        assertEquals(SseEvent.Finish("stop"),
            CloudLlm.parseSse("""data: {"choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":10}}"""))
    }

    @Test fun request_has_system_then_history() {
        val body = JSONObject(CloudLlm.requestBody("anthropic/claude-sonnet-5.5", "SYS",
            listOf(CloudLlm.Turn(true, "q1"), CloudLlm.Turn(false, "a1"), CloudLlm.Turn(false, ""), CloudLlm.Turn(true, "q2"))))
        assertEquals("anthropic/claude-sonnet-5.5", body.getString("model"))
        assertTrue(body.getBoolean("stream"))
        val msgs = body.getJSONArray("messages")
        assertEquals(listOf("system", "user", "assistant", "user"), (0 until msgs.length()).map { msgs.getJSONObject(it).getString("role") })
        assertEquals("q2", msgs.getJSONObject(3).getString("content"))
    }

    @Test fun errors_and_models() {
        assertTrue(CloudLlm.errorMessage(401, """{"error":{"code":401,"message":"No auth credentials found"}}""").startsWith("API key not accepted"))
        assertEquals("Out of OpenRouter credit", CloudLlm.errorMessage(402, "not json"))
        val models = CloudLlm.parseModels("""{"data":[
            {"id":"anthropic/claude-haiku-5.5","name":"Claude Haiku 5.5","context_length":1000000,"pricing":{"prompt":"0.0000001","completion":"0.0000005"}},
            {"id":"anthropic/claude-haiku-5.5:batch","name":"batch","pricing":{"prompt":"0","completion":"0"}}]}""")
        assertEquals(1, models.size)
        assertEquals(0.1, models[0].inPerM, 1e-9)
        assertEquals(0.5, models[0].outPerM, 1e-9)
    }
}
