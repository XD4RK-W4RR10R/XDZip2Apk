package com.example.domain

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Lightweight, zero-dependency arithmetic expression evaluator supporting +, -, ×, ÷, %,
 * parentheses, decimals, and unary +/- with BigDecimal precision.
 */
object CalculatorEngine {

    fun evaluate(rawExpression: String): Result<String> {
        val cleaned = rawExpression
            .replace("×", "*")
            .replace("÷", "/")
            .replace("−", "-")
            .replace(",", "")
            .trim()

        if (cleaned.isEmpty()) {
            return Result.success("0")
        }

        return runCatching {
            val parser = Parser(cleaned)
            val value = parser.parseExpression()
            if (!parser.isAtEnd()) {
                throw IllegalArgumentException("Unexpected token at ${parser.pos}")
            }
            formatResult(value)
        }
    }

    private fun formatResult(value: BigDecimal): String {
        val stripped = value.stripTrailingZeros()
        val normalized = if (stripped.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else stripped
        val plain = normalized.toPlainString()
        return if (plain.length > 16) {
            normalized.setScale(8, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        } else {
            plain
        }
    }

    private class Parser(private val input: String) {
        var pos: Int = 0

        fun isAtEnd(): Boolean {
            skipWhitespace()
            return pos >= input.length
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) {
                pos++
            }
        }

        private fun peek(): Char? {
            skipWhitespace()
            return if (pos < input.length) input[pos] else null
        }

        private fun consume(): Char {
            skipWhitespace()
            return input[pos++]
        }

        fun parseExpression(): BigDecimal {
            var left = parseTerm()
            while (true) {
                when (peek()) {
                    '+' -> {
                        consume()
                        left = left.add(parseTerm())
                    }
                    '-' -> {
                        consume()
                        left = left.subtract(parseTerm())
                    }
                    else -> return left
                }
            }
        }

        private fun parseTerm(): BigDecimal {
            var left = parsePostfix()
            while (true) {
                when (peek()) {
                    '*' -> {
                        consume()
                        left = left.multiply(parsePostfix())
                    }
                    '/' -> {
                        consume()
                        val right = parsePostfix()
                        if (right.compareTo(BigDecimal.ZERO) == 0) {
                            throw ArithmeticException("Division by zero")
                        }
                        left = left.divide(right, 10, RoundingMode.HALF_UP)
                    }
                    else -> return left
                }
            }
        }

        private fun parsePostfix(): BigDecimal {
            var value = parseUnary()
            while (peek() == '%') {
                consume()
                value = value.divide(BigDecimal(100), 10, RoundingMode.HALF_UP)
            }
            return value
        }

        private fun parseUnary(): BigDecimal {
            return when (peek()) {
                '+' -> {
                    consume()
                    parseUnary()
                }
                '-' -> {
                    consume()
                    parseUnary().negate()
                }
                else -> parsePrimary()
            }
        }

        private fun parsePrimary(): BigDecimal {
            skipWhitespace()
            val ch = peek() ?: throw IllegalArgumentException("Unexpected end of expression")
            if (ch == '(') {
                consume()
                val inner = parseExpression()
                if (peek() != ')') {
                    throw IllegalArgumentException("Missing closing parenthesis")
                }
                consume()
                return inner
            }
            val start = pos
            var seenDot = false
            while (pos < input.length) {
                val c = input[pos]
                if (c.isDigit()) {
                    pos++
                } else if (c == '.' && !seenDot) {
                    seenDot = true
                    pos++
                } else {
                    break
                }
            }
            if (pos == start) {
                throw IllegalArgumentException("Expected number at $pos")
            }
            val numberStr = input.substring(start, pos)
            if (numberStr == ".") {
                throw IllegalArgumentException("Invalid decimal point")
            }
            return BigDecimal(numberStr)
        }
    }
}
