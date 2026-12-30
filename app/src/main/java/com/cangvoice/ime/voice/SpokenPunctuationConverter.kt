package com.cangvoice.ime.voice

import com.cangvoice.ime.model.PunctuationRule
import java.util.regex.Pattern

/**
 * Converts spoken Cantonese & English punctuation words and voice commands into
 * actual symbols and editor actions — replicating iPhone-style spoken punctuation
 * on top of Google's Android SpeechRecognizer output.
 */
class SpokenPunctuationConverter(
    private var rules: List<PunctuationRule> = PunctuationRule.defaultRules()
) {
    data class ConversionResult(
        val rawText: String,
        val convertedText: String,
        val commands: List<String>,
        val wasConverted: Boolean
    )

    fun updateRules(newRules: List<PunctuationRule>) {
        rules = newRules
    }

    fun convert(rawInput: String): ConversionResult {
        if (rawInput.isEmpty()) {
            return ConversionResult(rawInput, "", emptyList(), false)
        }

        val activeRules = rules
            .filter { it.enabled && it.spoken.isNotBlank() }
            .sortedByDescending { it.spoken.length }

        var text = rawInput
        val triggeredCommands = mutableListOf<String>()
        var changed = false

        // 1. Handle command rules first (e.g. "刪除上一句", "全部刪除")
        for (rule in activeRules.filter { it.command != null }) {
            val result = replaceRule(text, rule, "")
            if (result.matched) {
                text = result.text
                triggeredCommands.add(rule.command!!)
                changed = true
            }
        }

        // 2. Handle literal punctuation & newline rules
        for (rule in activeRules.filter { it.command == null }) {
            val result = replaceRule(text, rule, rule.output)
            if (result.matched) {
                text = result.text
                changed = true
            }
        }

        // 3. Clean up spacing around CJK/English punctuation and newlines
        if (changed) {
            text = cleanupSpacing(text)
        }

        return ConversionResult(
            rawText = rawInput,
            convertedText = text,
            commands = triggeredCommands,
            wasConverted = changed
        )
    }

    private data class ReplaceOutcome(val text: String, val matched: Boolean)

    private fun replaceRule(input: String, rule: PunctuationRule, replacement: String): ReplaceOutcome {
        val spoken = rule.spoken.trim()
        if (spoken.isEmpty()) return ReplaceOutcome(input, false)

        return if (rule.isEnglish || spoken.all { it.code < 128 }) {
            // Word-boundary case-insensitive matching so "comma" never hits "command"
            val escaped = Pattern.quote(spoken)
            val pattern = Pattern.compile("(?i)(?<![A-Za-z0-9])$escaped(?![A-Za-z0-9])")
            val matcher = pattern.matcher(input)
            if (matcher.find()) {
                matcher.reset()
                val out = matcher.replaceAll(Pattern.quote(replacement).let {
                    replacement.replace("\\", "\\\\").replace("$", "\\$")
                })
                ReplaceOutcome(out, true)
            } else {
                ReplaceOutcome(input, false)
            }
        } else {
            if (!input.contains(spoken)) return ReplaceOutcome(input, false)
            // Light guard: don't convert if user literally asks about the word itself
            // e.g. "逗號兩個字", "逗號點寫", "逗號點打"
            val guardPattern = Pattern.compile(
                Pattern.quote(spoken) + "(?!(?:呢|這)?(?:兩個字|三個字|點寫|點打|係乜|點讀))"
            )
            val matcher = guardPattern.matcher(input)
            if (matcher.find()) {
                matcher.reset()
                val escapedRepl = replacement.replace("\\", "\\\\").replace("$", "\\$")
                ReplaceOutcome(matcher.replaceAll(escapedRepl), true)
            } else {
                ReplaceOutcome(input, false)
            }
        }
    }

    private fun cleanupSpacing(input: String): String {
        var s = input
        // Remove whitespace before and after fullwidth CJK punctuation and closing symbols
        s = s.replace(Regex("[ \\t]+([，。？！：；、）》」』～])"), "$1")
        s = s.replace(Regex("([，。？！：；、）》」』～])[ \\t]+"), "$1")
        // Remove whitespace right after CJK opening symbols
        s = s.replace(Regex("([（《「『])[ \\t]+"), "$1")
        // Remove whitespace immediately between adjacent CJK punctuation
        s = s.replace(Regex("([，。？！：；、])[ \\t]+([，。？！：；、])"), "$1$2")
        // Remove spaces around English punctuation before the mark
        s = s.replace(Regex("[ \\t]+([,.;:?!])"), "$1")
        // Remove spaces directly before/after newlines
        s = s.replace(Regex("[ \\t]*\\n[ \\t]*"), "\n")
        // Collapse double spaces introduced by command removals
        s = s.replace(Regex("[ \\t]{2,}"), " ")
        // Keep intentional trailing space after English punct like ", " unless right before newline
        s = s.replace(Regex("([,.;:?!]) \\n"), "$1\n")
        return s.trimStart(' ', '\t')
    }
}
