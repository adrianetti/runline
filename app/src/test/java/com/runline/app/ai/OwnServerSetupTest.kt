package com.runline.app.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnServerSetupTest {
    @Test fun aCodeCarriesTheAddressAndTheKey() {
        val setup = OwnServerSetup.read(" runline://own-server#address=https%3A%2F%2FServer.example%3A8443%2Fv1&key=a%2Bb+c%26d\n")!!
        assertEquals("https://server.example:8443", setup.address)
        assertEquals("server.example:8443", setup.host)
        assertEquals("a+b+c&d", setup.key)
    }

    @Test fun aServerWithoutAKeyHasACodeToo() {
        assertEquals("", OwnServerSetup.read("runline://own-server#address=server.example")!!.key)
        assertEquals("", OwnServerSetup.read("runline://own-server#address=server.example&key=")!!.key)
    }

    @Test fun incompleteOrUnsafeCodesAreRefused() {
        val refused =
            listOf(
                "",
                "key=secret",
                "address=",
                "address=http%3A%2F%2Fserver.example",
                "address=https%3A%2F%2Fuser%40server.example",
                "address=https%3A%2F%2Fserver.example%2Fpath",
                "address=server.example&key=two%20words",
                "address=server.example&key=%zz",
                "address=server.example&key=" + "k".repeat(513),
                "address=server.example&other=" + "x".repeat(2_000),
            )
        for (fields in refused) assertNull(fields, OwnServerSetup.read("runline://own-server#$fields"))
    }

    @Test fun onlyRunlinesOwnLinkIsACode() {
        assertTrue(OwnServerSetup.isCode(" runline://own-server#address=x"))
        val others = listOf(null, "", "https://server.example", "runline://own-server-other#address=x", "runline://spotify-callback?code=1")
        for (other in others) assertFalse("$other", OwnServerSetup.isCode(other))
        assertNull(OwnServerSetup.read("https://server.example"))
    }
}
