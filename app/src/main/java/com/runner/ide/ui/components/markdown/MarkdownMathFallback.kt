package com.runner.ide.ui.components

import android.webkit.WebView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.*

private val MATH_SYMBOL_MAP: Map<String, String> = mapOf(
    // Греческий алфавит (строчные)
    "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ",
    "epsilon" to "ε", "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η",
    "theta" to "θ", "vartheta" to "ϑ", "iota" to "ι", "kappa" to "κ",
    "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ",
    "pi" to "π", "varpi" to "ϖ", "rho" to "ρ", "varrho" to "ϱ",
    "sigma" to "σ", "varsigma" to "ς", "tau" to "τ", "upsilon" to "υ",
    "phi" to "φ", "varphi" to "φ", "chi" to "χ", "psi" to "ψ", "omega" to "ω",
    // Греческий алфавит (заглавные)
    "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ",
    "Xi" to "Ξ", "Pi" to "Π", "Sigma" to "Σ", "Upsilon" to "Υ",
    "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
    // Операторы, отношения, стрелки, логика и множества
    "pm" to "±", "mp" to "∓", "times" to "×", "div" to "÷",
    "cdot" to "·", "ast" to "∗", "star" to "⋆", "circ" to "∘",
    "bullet" to "•", "oplus" to "⊕", "otimes" to "⊗",
    "le" to "≤", "leq" to "≤", "leqslant" to "≤",
    "ge" to "≥", "geq" to "≥", "geqslant" to "≥",
    "ne" to "≠", "neq" to "≠",
    "approx" to "≈", "equiv" to "≡", "sim" to "∼", "simeq" to "≃",
    "cong" to "≅", "propto" to "∝", "ll" to "≪", "gg" to "≫",
    "to" to "→", "rightarrow" to "→", "longrightarrow" to "→",
    "leftarrow" to "←", "longleftarrow" to "←", "leftrightarrow" to "↔",
    "mapsto" to "↦", "Rightarrow" to "⇒", "Longrightarrow" to "⇒",
    "Leftarrow" to "⇐", "Leftrightarrow" to "⇔", "iff" to "⇔", "implies" to "⇒",
    "forall" to "∀", "exists" to "∃", "nexists" to "∄",
    "in" to "∈", "notin" to "∉", "ni" to "∋",
    "emptyset" to "∅", "varnothing" to "∅",
    "subset" to "⊂", "subseteq" to "⊆", "supset" to "⊃", "supseteq" to "⊇",
    "cup" to "∪", "cap" to "∩", "setminus" to "∖",
    "land" to "∧", "wedge" to "∧", "lor" to "∨", "vee" to "∨",
    "neg" to "¬", "lnot" to "¬",
    "infty" to "∞", "partial" to "∂", "nabla" to "∇",
    "sum" to "∑", "prod" to "∏", "coprod" to "∐",
    "int" to "∫", "iint" to "∬", "iiint" to "∭", "oint" to "∮",
    "cdots" to "⋯", "ldots" to "…", "dots" to "…", "vdots" to "⋮", "ddots" to "⋱",
    "angle" to "∠", "perp" to "⊥", "parallel" to "∥", "triangle" to "△",
    "degree" to "°", "prime" to "′",
    "langle" to "⟨", "rangle" to "⟩",
    "lceil" to "⌈", "rceil" to "⌉", "lfloor" to "⌊", "rfloor" to "⌋",
    "quad" to "  ", "qquad" to "   "
)

private val MATH_OPERATOR_NAMES: Set<String> = setOf(
    "sin", "cos", "tan", "cot", "sec", "csc",
    "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh",
    "log", "ln", "exp", "lim", "limsup", "liminf",
    "sup", "inf", "max", "min", "arg", "deg", "det",
    "dim", "gcd", "hom", "ker", "Pr", "mod"
)

private val MATH_NOOP_COMMANDS: Set<String> = setOf(
    "displaystyle", "textstyle", "scriptstyle", "scriptscriptstyle",
    "limits", "nolimits", "nonumber", "notag",
    "big", "Big", "bigg", "Bigg",
    "bigl", "bigr", "Bigl", "Bigr", "biggl", "biggr", "Biggl", "Biggr",
    "middle"
)

private val MATH_BLACKBOARD_MAP: Map<Char, String> = mapOf(
    'R' to "ℝ", 'N' to "ℕ", 'Z' to "ℤ", 'Q' to "ℚ",
    'C' to "ℂ", 'P' to "ℙ", 'E' to "𝔼", 'H' to "ℍ"
)

private val SUPERSCRIPT_MAP: Map<Char, Char> = mapOf(
    '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
    '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
    '+' to '⁺', '-' to '⁻', '=' to '⁼', '(' to '⁽', ')' to '⁾',
    'n' to 'ⁿ', 'i' to 'ⁱ'
)

private val SUBSCRIPT_MAP: Map<Char, Char> = mapOf(
    '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
    '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
    '+' to '₊', '-' to '₋', '=' to '₌', '(' to '₍', ')' to '₎',
    'a' to 'ₐ', 'e' to 'ₑ', 'i' to 'ᵢ', 'j' to 'ⱼ', 'k' to 'ₖ',
    'm' to 'ₘ', 'n' to 'ₙ', 'o' to 'ₒ', 'r' to 'ᵣ', 'x' to 'ₓ'
)

private val MATH_MULTI_SPACE_REGEX = Regex("[ \\t]{2,}")

/**
 * Преобразует LaTeX-формулу в читаемый Unicode-текст для inline-математики,
 * стриминга и офлайн-фолбэка (без WebView/KaTeX).
 */
internal fun formatMathFallback(latex: String): String {
    if (latex.isBlank()) return ""
    val raw = formatMathExpr(latex.trim(), depth = 0)
    return raw
        .split('\n')
        .joinToString("\n") { line ->
            MATH_MULTI_SPACE_REGEX.replace(line, " ").trim()
        }
        .trim()
}

private fun formatMathExpr(input: String, depth: Int): String {
    if (input.isEmpty() || depth > 12) return input
    val sb = StringBuilder(input.length)
    var i = 0
    val len = input.length

    while (i < len) {
        val ch = input[i]

        if (ch == '\\') {
            if (i + 1 >= len) {
                i++
                continue
            }
            val next = input[i + 1]
            if (!next.isLetter()) {
                when (next) {
                    '\\' -> sb.append('\n')
                    '{' -> sb.append('{')
                    '}' -> sb.append('}')
                    '|' -> sb.append('‖')
                    '%', '$', '_', '#', '&' -> sb.append(next)
                    ',', ';', ':', ' ' -> sb.append(' ')
                    '!' -> Unit
                    else -> sb.append(next)
                }
                i += 2
                continue
            }

            var cmdEnd = i + 1
            while (cmdEnd < len && input[cmdEnd].isLetter()) cmdEnd++
            val cmd = input.substring(i + 1, cmdEnd)
            i = cmdEnd

            when (cmd) {
                "frac", "dfrac", "tfrac", "cfrac" -> {
                    val numGroup = readMathBraceGroup(input, i)
                    if (numGroup != null) {
                        val denGroup = readMathBraceGroup(input, numGroup.second)
                        val num = formatMathExpr(numGroup.first, depth + 1).trim()
                        if (denGroup != null) {
                            val den = formatMathExpr(denGroup.first, depth + 1).trim()
                            val numFormatted = if (needsMathGroupParens(num, isDenominator = false)) "($num)" else num
                            val denFormatted = if (needsMathGroupParens(den, isDenominator = true)) "($den)" else den
                            sb.append(numFormatted).append('/').append(denFormatted)
                            i = denGroup.second
                        } else {
                            sb.append(num)
                            i = numGroup.second
                        }
                    }
                }

                "sqrt" -> {
                    var scan = skipHorizontalSpaces(input, i)
                    var degree: String? = null
                    if (scan < len && input[scan] == '[') {
                        val closeBracket = input.indexOf(']', scan + 1)
                        if (closeBracket > scan) {
                            degree = input.substring(scan + 1, closeBracket)
                            scan = closeBracket + 1
                        }
                    }
                    val rootPrefix = when (degree?.trim()) {
                        null, "", "2" -> "√"
                        "3" -> "∛"
                        "4" -> "∜"
                        else -> "${formatMathScript(degree, isSuper = true, depth = depth + 1)}√"
                    }
                    val argGroup = readMathBraceGroup(input, scan)
                    if (argGroup != null) {
                        val inner = formatMathExpr(argGroup.first, depth + 1).trim()
                        if (inner.isEmpty()) {
                            sb.append(rootPrefix)
                        } else if (inner.length == 1 || inner.all { it.isDigit() }) {
                            sb.append(rootPrefix).append(inner)
                        } else {
                            sb.append(rootPrefix).append('(').append(inner).append(')')
                        }
                        i = argGroup.second
                    } else {
                        sb.append(rootPrefix)
                        i = scan
                    }
                }

                "text", "textrm", "textbf", "textit", "mbox" -> {
                    val grp = readMathBraceGroup(input, i)
                    if (grp != null) {
                        sb.append(grp.first)
                        i = grp.second
                    }
                }

                "mathrm", "mathbf", "mathit", "mathsf", "mathtt", "operatorname", "mathcal" -> {
                    val grp = readMathBraceGroup(input, i)
                    if (grp != null) {
                        sb.append(formatMathExpr(grp.first, depth + 1))
                        i = grp.second
                    }
                }

                "mathbb" -> {
                    val grp = readMathBraceGroup(input, i)
                    if (grp != null) {
                        for (c in grp.first) {
                            sb.append(MATH_BLACKBOARD_MAP[c] ?: c.toString())
                        }
                        i = grp.second
                    }
                }

                "binom" -> {
                    val nGrp = readMathBraceGroup(input, i)
                    val kGrp = if (nGrp != null) readMathBraceGroup(input, nGrp.second) else null
                    if (nGrp != null && kGrp != null) {
                        val n = formatMathExpr(nGrp.first, depth + 1).trim()
                        val k = formatMathExpr(kGrp.first, depth + 1).trim()
                        sb.append("C(").append(n).append(", ").append(k).append(')')
                        i = kGrp.second
                    }
                }

                "overline", "bar", "hat", "widehat", "tilde", "widetilde", "vec" -> {
                    val grp = readMathBraceGroup(input, i)
                    if (grp != null) {
                        val inner = formatMathExpr(grp.first, depth + 1).trim()
                        if (inner.length == 1) {
                            val combining = when (cmd) {
                                "overline", "bar" -> '\u0304'
                                "hat", "widehat" -> '\u0302'
                                "tilde", "widetilde" -> '\u0303'
                                else -> '\u20D7'
                            }
                            sb.append(inner).append(combining)
                        } else {
                            val label = when (cmd) {
                                "overline", "bar" -> "bar"
                                "hat", "widehat" -> "hat"
                                "tilde", "widetilde" -> "tilde"
                                else -> "vec"
                            }
                            sb.append(label).append('(').append(inner).append(')')
                        }
                        i = grp.second
                    }
                }

                "left", "right" -> {
                    val scan = skipHorizontalSpaces(input, i)
                    if (scan < len && input[scan] == '.') {
                        i = scan + 1
                    }
                }

                "begin", "end", "color" -> {
                    val grp = readMathBraceGroup(input, i)
                    if (grp != null) {
                        i = grp.second
                    }
                }

                "bmod", "pmod" -> sb.append("mod")

                else -> {
                    val mapped = MATH_SYMBOL_MAP[cmd]
                    when {
                        mapped != null -> sb.append(mapped)
                        cmd in MATH_OPERATOR_NAMES -> sb.append(cmd)
                        cmd in MATH_NOOP_COMMANDS -> Unit
                        else -> sb.append('\\').append(cmd)
                    }
                }
            }
            continue
        }

        if (ch == '^' || ch == '_') {
            val isSuper = ch == '^'
            val arg = readMathScriptArg(input, i + 1)
            if (arg != null) {
                sb.append(formatMathScript(arg.first, isSuper = isSuper, depth = depth + 1))
                i = arg.second
            } else {
                sb.append(ch)
                i++
            }
            continue
        }

        if (ch == '{') {
            val grp = readMathBraceGroup(input, i)
            if (grp != null) {
                sb.append(formatMathExpr(grp.first, depth + 1))
                i = grp.second
                continue
            }
        }

        if (ch == '&') {
            sb.append(' ')
            i++
            continue
        }

        sb.append(ch)
        i++
    }

    return sb.toString()
}

private fun skipHorizontalSpaces(input: String, start: Int): Int {
    var pos = start
    while (pos < input.length && (input[pos] == ' ' || input[pos] == '\t')) {
        pos++
    }
    return pos
}

private fun readMathBraceGroup(input: String, start: Int): Pair<String, Int>? {
    val pos = skipHorizontalSpaces(input, start)
    if (pos >= input.length || input[pos] != '{') return null
    var depth = 0
    var idx = pos
    while (idx < input.length) {
        if (input[idx] == '\\' && idx + 1 < input.length) {
            idx += 2
            continue
        }
        when (input[idx]) {
            '{' -> depth++
            '}' -> {
                depth--
                if (depth == 0) {
                    return input.substring(pos + 1, idx) to (idx + 1)
                }
            }
        }
        idx++
    }
    // Незакрытая группа (например, во время стриминга) — отдаём хвост как есть
    return input.substring(pos + 1) to input.length
}

private fun readMathScriptArg(input: String, start: Int): Pair<String, Int>? {
    val pos = skipHorizontalSpaces(input, start)
    if (pos >= input.length) return null
    if (input[pos] == '{') {
        return readMathBraceGroup(input, pos)
    }
    if (input[pos] == '\\' && pos + 1 < input.length && input[pos + 1].isLetter()) {
        var end = pos + 1
        while (end < input.length && input[end].isLetter()) end++
        return input.substring(pos, end) to end
    }
    return input.substring(pos, pos + 1) to (pos + 1)
}

private fun formatMathScript(raw: String, isSuper: Boolean, depth: Int): String {
    val formatted = formatMathExpr(raw, depth).trim()
    if (formatted.isEmpty()) return ""
    val map = if (isSuper) SUPERSCRIPT_MAP else SUBSCRIPT_MAP
    if (formatted.all { it in map }) {
        val sb = StringBuilder(formatted.length)
        for (c in formatted) {
            sb.append(map[c])
        }
        return sb.toString()
    }
    val prefix = if (isSuper) "^" else "_"
    return if (formatted.length == 1) "$prefix$formatted" else "$prefix($formatted)"
}

private fun needsMathGroupParens(expr: String, isDenominator: Boolean): Boolean {
    val trimmed = expr.trim()
    if (trimmed.length <= 1) return false
    if (trimmed.startsWith('(') && trimmed.endsWith(')')) {
        var depth = 0
        var enclosesAll = true
        for (idx in trimmed.indices) {
            when (trimmed[idx]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0 && idx < trimmed.lastIndex) {
                        enclosesAll = false
                        break
                    }
                }
            }
        }
        if (enclosesAll && depth == 0) return false
    }
    if (trimmed.any { ch ->
            ch == ' ' || ch == '+' || ch == '-' || ch == '−' || ch == '=' ||
                ch == '/' || ch == '×' || ch == '·' || ch == '±' || ch == ',' || ch == '\n'
        }
    ) {
        return true
    }
    if (isDenominator && trimmed[0].isDigit() && trimmed.any { !it.isDigit() && it != '.' }) {
        return true
    }
    return false
}
