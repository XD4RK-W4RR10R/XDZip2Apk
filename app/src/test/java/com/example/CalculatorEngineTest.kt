package com.example

import com.example.domain.CalculatorEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalculatorEngineTest {

    @Test
    fun `evaluates operator precedence and unicode symbols`() {
        assertEquals("14", CalculatorEngine.evaluate("2 + 3 × 4").getOrThrow())
        assertEquals("20", CalculatorEngine.evaluate("(2 + 3) × 4").getOrThrow())
        assertEquals("2.5", CalculatorEngine.evaluate("10 ÷ 4").getOrThrow())
        assertEquals("5", CalculatorEngine.evaluate("12 − 7").getOrThrow())
    }

    @Test
    fun `evaluates percentages and negative numbers`() {
        assertEquals("0.5", CalculatorEngine.evaluate("50%").getOrThrow())
        assertEquals("-3", CalculatorEngine.evaluate("-8 + 5").getOrThrow())
        assertEquals("15", CalculatorEngine.evaluate("200 × 7.5%").getOrThrow())
    }

    @Test
    fun `division by zero returns failure`() {
        val result = CalculatorEngine.evaluate("10 ÷ 0")
        assertTrue(result.isFailure)
    }
}
