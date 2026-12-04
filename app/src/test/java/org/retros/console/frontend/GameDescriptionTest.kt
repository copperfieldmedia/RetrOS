package org.retros.console.frontend

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GameDescriptionTest {
    @Test fun cachedProviderDescriptionDecodesNamedEntitiesForDisplay() {
        val cachedDescription = "Play &quot;Pinball&quot; &amp; more &copy; 2026."
        assertEquals("Play \"Pinball\" & more © 2026.", decodeDescriptionEntities(cachedDescription))
    }

    @Test fun decimalAndHexadecimalEntitiesSupportUnicode() {
        assertEquals("\"quotes\" 'apostrophe' 🎮", decodeDescriptionEntities("&#34;quotes&#x22; &#39;apostrophe&#X27; &#x1F3AE;"))
    }

    @Test fun plainTextMarkupComparisonsAndWhitespaceStayIntact() {
        val description = "  Press <START>  if score < 100 & lives > 0.\n\nLiteral <b>bold</b>.\tNext.  "
        assertEquals(description, decodeDescriptionEntities(description))
        assertEquals("<START>\n  next", decodeDescriptionEntities("&lt;START&gt;\n  next"))
    }

    @Test fun decodingIsSinglePass() {
        assertEquals("&quot;literal&quot; &amp;", decodeDescriptionEntities("&amp;quot;literal&amp;quot; &amp;amp;"))
    }

    @Test fun unknownMalformedAndInvalidEntitiesStayVisible() {
        val description = "&unknownEntity; &quot &#; &#x; &#xGG; &#0; &#xD800; &#1114112; &#999999999999999999999;"
        assertEquals(description, decodeDescriptionEntities(description))
    }
}
