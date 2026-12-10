package com.xaarlox.keytlin.data.remote.hibp

import com.xaarlox.keytlin.domain.breach.PasswordBreachResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class HibpPasswordBreachCheckerTest {

    /** Records every prefix sent to the "server" */
    private class FakePwnedPasswordsApi(private val body: String) : PwnedPasswordsApi {
        val requestedPrefixes = mutableListOf<String>()
        var failing = false

        override suspend fun range(hashPrefix: String): ResponseBody {
            requestedPrefixes += hashPrefix
            if (failing) throw IOException("offline")
            return body.toResponseBody()
        }
    }

    // SHA-1("password") = 5BAA6 1E4C9B93F3F0682250B6CF8331B7EE68FD8
    private val api = FakePwnedPasswordsApi(
        """
        0018A45C4D1DEF81644B54AB7F969B88D65:0
        1E4C9B93F3F0682250B6CF8331B7EE68FD8:9545824
        011053FD0102E94D6AE2F8B83D76FAF94F6:1
        """.trimIndent()
    )
    private val checker = HibpPasswordBreachChecker(api, ioDispatcher = Dispatchers.Unconfined)

    @Test
    fun onlyFiveCharacterHashPrefixLeavesTheDevice() = runTest {
        checker.check("password")

        assertEquals(listOf("5BAA6"), api.requestedPrefixes)
    }

    @Test
    fun breachedPassword_isFoundWithOccurrenceCount() = runTest {
        assertEquals(PasswordBreachResult.Found(9_545_824), checker.check("password"))
    }

    @Test
    fun passwordNotInRange_isNotFound() = runTest {
        // The fake returns the same list for any prefix; this hash suffix is not in it
        assertEquals(PasswordBreachResult.NotFound, checker.check("x7#Lq!v9Zr2@pW"))
    }

    @Test
    fun paddingLinesWithZeroCount_areIgnored() {
        val parsed = HibpPasswordBreachChecker.parseRange("ABC:0\nDEF:3\r\nbroken line\n")

        assertEquals(mapOf("DEF" to 3L), parsed)
    }

    @Test
    fun sameHashPrefix_isRequestedOnlyOnce() = runTest {
        checker.check("password")
        checker.check("password")

        assertEquals(1, api.requestedPrefixes.size)
    }

    @Test
    fun networkFailure_reportsUnavailable() = runTest {
        api.failing = true

        assertEquals(PasswordBreachResult.Unavailable, checker.check("password"))
    }

    @Test
    fun emptyPassword_isNotSent() = runTest {
        assertEquals(PasswordBreachResult.NotFound, checker.check(""))
        assertTrue(api.requestedPrefixes.isEmpty())
    }
}