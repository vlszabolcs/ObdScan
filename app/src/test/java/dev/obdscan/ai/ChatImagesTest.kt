package dev.obdscan.ai

import dev.obdscan.ui.ChatMsg
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChatImagesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun scaling() {
        assertEquals(1, ChatImages.sampleSize(1000, 800, 1024))
        assertEquals(2, ChatImages.sampleSize(4000, 3000, 1024))      // decodes 2000 px, then scaled to 1024
        assertEquals(1024 to 768, ChatImages.fit(4000, 3000, 1024))
        assertEquals(576 to 1024, ChatImages.fit(2250, 4000, 1024))
        assertEquals(640 to 480, ChatImages.fit(640, 480, 1024))      // never scaled up
    }

    @Test fun names_are_checked() {
        assertTrue(ChatImages.isValidName("3f2a9c1e-1b2c-4d5e-8f90-123456789abc.jpg"))
        assertFalse(ChatImages.isValidName("../chats/a.json"))
        assertFalse(ChatImages.isValidName("x.png"))
    }

    @Test fun photos_saved_with_chat_and_deleted_with_it() {
        val images = ChatImages(File(tmp.root, "img"))
        val store = ChatStore(File(tmp.root, "chats"), images)
        File(tmp.root, "img/abc.jpg").writeText("jpeg")
        val msgs = listOf(ChatMsg(true, "What is this light?", images = listOf("abc.jpg")), ChatMsg(false, "Oil pressure."))
        store.save(StoredChat("c", "Light", 1, 2, msgs))
        assertEquals(listOf("abc.jpg"), store.load("c")!!.messages[0].images)
        assertEquals("User: [sent a photo] What is this light?\nAssistant: Oil pressure.", ChatStore.recap(msgs))
        store.delete("c")
        assertFalse(File(tmp.root, "img/abc.jpg").exists())
    }

    @Test fun cloud_request_with_photo() {
        val body = JSONObject(CloudLlm.requestBody("m", "SYS", listOf(
            CloudLlm.Turn(true, "q1"), CloudLlm.Turn(false, "a1"),
            CloudLlm.Turn(true, "What is this?", listOf("data:image/jpeg;base64,AAA")))))
        val msgs = body.getJSONArray("messages")
        assertEquals("q1", msgs.getJSONObject(1).getString("content"))        // plain text stays a string
        val parts = msgs.getJSONObject(3).getJSONArray("content")
        assertEquals("text", parts.getJSONObject(0).getString("type"))
        assertEquals("What is this?", parts.getJSONObject(0).getString("text"))
        assertEquals("image_url", parts.getJSONObject(1).getString("type"))
        assertEquals("data:image/jpeg;base64,AAA", parts.getJSONObject(1).getJSONObject("image_url").getString("url"))
    }

    @Test fun vision_models_and_errors() {
        val models = CloudLlm.parseModels("""{"data":[
            {"id":"a/see","name":"See","architecture":{"input_modalities":["text","image"]},"pricing":{"prompt":"0","completion":"0"}},
            {"id":"a/text","name":"Text","architecture":{"input_modalities":["text"]},"pricing":{"prompt":"0","completion":"0"}},
            {"id":"a/old","name":"Old","pricing":{"prompt":"0","completion":"0"}}]}""")
        assertEquals(listOf(true, false, false), models.map { it.vision })
        assertTrue(CloudLlm.errorMessage(404, """{"error":{"message":"No endpoints found that support image input"}}""")
            .startsWith("This model can't see photos"))
        assertTrue(CloudLlm.errorMessage(404, """{"error":{"message":"No endpoints found for x"}}""").startsWith("Model not found"))
    }
}
