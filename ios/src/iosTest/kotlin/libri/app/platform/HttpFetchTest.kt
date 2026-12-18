package libri.app.platform

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertFailsWith

/** No network is assumed: only the errors that are decided before a request leaves are tested. */
class HttpFetchTest {
    @Test
    fun aBadUrlIsAnIoError() {
        assertFailsWith<IOException> { HttpFetch.get("not a url", emptyMap(), 1000) }
        assertFailsWith<IOException> { HttpFetch.get("", emptyMap(), 1000) }
    }

    @Test
    fun anAddressOutsideTheDictionariesIsRefused() {
        assertFailsWith<IOException> { HttpFetch.get("https://example.com/", emptyMap(), 1000) }
        assertFailsWith<IOException> { HttpFetch.get("http://en.wiktionary.org/", emptyMap(), 1000) }
        assertFailsWith<IOException> { HttpFetch.get("https://evil.test/https://en.wiktionary.org/", emptyMap(), 1000) }
        assertFailsWith<IOException> { HttpFetch.get("file:///etc/passwd", emptyMap(), 1000) }
    }
}
