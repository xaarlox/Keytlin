package com.xaarlox.keytlin.domain.service

import com.xaarlox.keytlin.domain.models.CharacterSets
import com.xaarlox.keytlin.domain.models.GeneratorOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordGeneratorTest {

    private val generator = PasswordGenerator()

    @Test
    fun generatedPassword_hasRequestedLength() {
        listOf(GeneratorOptions.MIN_LENGTH, 13, GeneratorOptions.MAX_LENGTH).forEach { length ->
            assertEquals(length, generator.generate(GeneratorOptions(length = length)).length)
        }
    }

    @Test
    fun everyEnabledCharacterSet_isAlwaysPresent() {
        // Even at minimum length, each chosen set must appear (sites often require it)
        repeat(REPEATS) {
            val password =
                generator.generate(GeneratorOptions(length = GeneratorOptions.MIN_LENGTH))

            listOf(
                CharacterSets.UPPER,
                CharacterSets.LOWER,
                CharacterSets.DIGITS,
                CharacterSets.SYMBOLS
            )
                .forEach { set -> assertTrue("$password lacks [$set]", password.any { it in set }) }
        }
    }

    @Test
    fun disabledCharacterSets_areNeverUsed() {
        val options = GeneratorOptions(length = 32, useUpper = false, useSymbols = false)
        val allowed = CharacterSets.LOWER + CharacterSets.DIGITS

        repeat(REPEATS) {
            val password = generator.generate(options)
            assertTrue(password, password.all { it in allowed })
        }
    }

    @Test
    fun noSetsEnabled_fallsBackToLowercase() {
        val options = GeneratorOptions(
            useUpper = false,
            useLower = false,
            useDigits = false,
            useSymbols = false
        )

        assertTrue(generator.generate(options).all { it in CharacterSets.LOWER })
    }

    private companion object {
        const val REPEATS = 200
    }
}