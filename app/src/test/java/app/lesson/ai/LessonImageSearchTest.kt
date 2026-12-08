package app.lesson.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LessonImageSearchTest {
    @Test fun routesOnlyExplicitPhotoSearchInAllThreeLanguages() {
        assertEquals("Марии Кюри", LessonImageSearch.queryFor("Найди фото Марии Кюри"))
        assertEquals("a kingfisher", LessonImageSearch.queryFor("Show me an image of a kingfisher"))
        assertEquals("un pescăraș", LessonImageSearch.queryFor("Găsește o imagine cu un pescăraș"))
        assertNull(LessonImageSearch.queryFor("Построй вращаемый куб"))
        assertNull(LessonImageSearch.queryFor("Как найти изображения?"))
    }

    @Test fun validatesExactHttpsHostAndRejectsUserInfoOrPorts() {
        assertTrue(LessonImageSearch.allowed("https://upload.wikimedia.org/a.png", "upload.wikimedia.org"))
        assertFalse(LessonImageSearch.allowed("https://upload.wikimedia.org.evil.test/a.png", "upload.wikimedia.org"))
        assertFalse(LessonImageSearch.allowed("http://upload.wikimedia.org/a.png", "upload.wikimedia.org"))
        assertFalse(LessonImageSearch.allowed("https://user@upload.wikimedia.org/a.png", "upload.wikimedia.org"))
        assertFalse(LessonImageSearch.allowed("https://upload.wikimedia.org:443/a.png", "upload.wikimedia.org"))
        assertEquals("upload.wikimedia.org", LessonImageSearch.thumbnailHost("https://upload.wikimedia.org/thumb/a.jpg"))
        assertEquals("thumb.wikimedia.org", LessonImageSearch.thumbnailHost("https://thumb.wikimedia.org/thumb/a.jpg"))
        assertNull(LessonImageSearch.thumbnailHost("https://thumb.wikimedia.org.evil.test/a.png"))
        assertNull(LessonImageSearch.thumbnailHost("https://user@thumb.wikimedia.org/a.png"))
    }

    @Test fun acceptsOnlyReusableAttributedRasterResultsAndRestoresTheExactAttachment() {
        val response = JSONObject("""{"query":{"pages":[
           {"pageid":9,"index":1,"title":"File:Bird.jpg","imageinfo":[{"thumburl":"https://thumb.wikimedia.org/thumb/a.jpg?utm_source=commons.wikimedia.org",
           "url":"https://upload.wikimedia.org/a.jpg","descriptionurl":"https://commons.wikimedia.org/wiki/File:Bird.jpg",
           "width":1600,"height":1200,"mime":"image/jpeg",
           "extmetadata":{"LicenseShortName":{"value":"CC BY-SA 4.0"},"Artist":{"value":"<b>Alice</b>"}}}]},
           {"pageid":10,"index":2,"title":"File:Private.png","imageinfo":[{"thumburl":"https://upload.wikimedia.org/thumb/b.png",
           "descriptionurl":"https://commons.wikimedia.org/wiki/File:Private.png","width":100,"height":80,"mime":"image/png",
           "extmetadata":{"LicenseShortName":{"value":"Not reusable"},"Artist":{"value":"Bob"}}}]}
        ]}}""")
        val attachment = LessonImageSearch.parse(response).single()
        assertEquals(9L, attachment.imageId)
        assertEquals("thumb.wikimedia.org", LessonImageSearch.thumbnailHost(attachment.thumbnailUrl))
        assertEquals("Alice", attachment.creator)
        assertEquals("CC BY-SA 4.0", attachment.license)
        assertEquals(attachment, ChatImageAttachment.read(attachment.json()))
    }
}
