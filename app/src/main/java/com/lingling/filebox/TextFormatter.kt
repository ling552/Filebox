package com.lingling.filebox

import org.w3c.dom.Document
import org.w3c.dom.Node
import java.io.StringReader
import java.io.StringWriter
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.xml.sax.InputSource

/** Pure formatting logic kept separate from the Android editor UI. */
object TextFormatter {
    data class Result(val text: String? = null, val error: String? = null) {
        val isSuccess: Boolean get() = text != null
    }

    fun formatForFile(filename: String, input: String): Result = when (filename.substringAfterLast('.', "").lowercase()) {
        "json" -> formatJson(input)
        "xml" -> formatXml(input)
        else -> Result(error = "仅支持 JSON 和 XML 文件")
    }

    fun formatJson(input: String): Result = try {
        val parser = JsonParser(input)
        val value = parser.parse()
        Result(JsonWriter().write(value))
    } catch (e: FormatException) {
        Result(error = "JSON 格式错误：${e.message}")
    }

    fun formatXml(input: String): Result {
        val declaration = Regex("^\\s*(<\\?xml\\s+[^?]*\\?>)", RegexOption.IGNORE_CASE)
            .find(input)?.groupValues?.get(1)
            ?: "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
        return try {
            if (Regex("<!DOCTYPE", RegexOption.IGNORE_CASE).containsMatchIn(input)) {
                throw FormatException("不允许使用 DOCTYPE 或外部实体")
            }
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
                isXIncludeAware = false
                isExpandEntityReferences = false
                // Android 8+ implementations may not support these JAXP 1.5
                // attributes. Secure-processing and doctype rejection remain
                // active when the optional attributes are unavailable.
                trySetAttribute(this, "http://javax.xml.XMLConstants/property/accessExternalDTD", "")
                trySetAttribute(this, "http://javax.xml.XMLConstants/property/accessExternalSchema", "")
            }
            val document = factory.newDocumentBuilder().parse(InputSource(StringReader(input)))
            Result(declaration + "\n" + serialize(document))
        } catch (e: FormatException) {
            Result(error = "XML 格式错误：${e.message}")
        } catch (e: Exception) {
            Result(error = "XML 格式错误：${e.message ?: "内容无法解析"}")
        }
    }

    private fun trySetAttribute(factory: DocumentBuilderFactory, name: String, value: String) {
        try {
            factory.setAttribute(name, value)
        } catch (_: Exception) {
            // ACCESS_EXTERNAL_* is not implemented by some Android parsers.
        }
    }

    private fun serialize(document: Document): String {
        val out = StringBuilder()
        var wroteNode = false
        for (i in 0 until document.childNodes.length) {
            val node = document.childNodes.item(i)
            if (node.nodeType == Node.TEXT_NODE && node.nodeValue.isBlank()) continue
            if (wroteNode) out.append('\n')
            appendNode(node, out, 0, inline = false)
            wroteNode = true
        }
        return out.toString()
    }

    /** Formatting whitespace is safe only for a pure element structure. */
    private fun appendNode(node: Node, out: StringBuilder, depth: Int, inline: Boolean) {
        when (node.nodeType) {
            Node.ELEMENT_NODE -> {
                if (!inline) out.append("  ".repeat(depth))
                out.append('<').append(node.nodeName)
                val attrs = node.attributes
                for (i in 0 until attrs.length) {
                    val attr = attrs.item(i)
                    out.append(' ').append(attr.nodeName).append("=\"")
                        .append(escapeXml(attr.nodeValue, true)).append('"')
                }
                val children = (0 until node.childNodes.length).map { node.childNodes.item(it) }
                if (children.isEmpty()) {
                    out.append("/>")
                    return
                }
                out.append('>')
                val preserveSpace = node.attributes.getNamedItem("xml:space")?.nodeValue == "preserve"
                val hasText = children.any { it.nodeType == Node.TEXT_NODE && it.nodeValue.isNotEmpty() }
                val hasCdata = children.any { it.nodeType == Node.CDATA_SECTION_NODE }
                val hasStructuredChild = children.any {
                    it.nodeType == Node.ELEMENT_NODE || it.nodeType == Node.COMMENT_NODE ||
                        it.nodeType == Node.PROCESSING_INSTRUCTION_NODE
                }
                val mixed = inline || preserveSpace || (hasStructuredChild && (hasText || hasCdata))
                if (mixed) {
                    children.forEach { appendNode(it, out, depth + 1, inline = true) }
                } else {
                    val meaningfulChildren = children.filterNot {
                        it.nodeType == Node.TEXT_NODE && it.nodeValue.isBlank()
                    }
                    meaningfulChildren.forEach { child ->
                        out.append('\n')
                        appendNode(child, out, depth + 1, inline = false)
                    }
                    if (meaningfulChildren.isNotEmpty()) out.append('\n').append("  ".repeat(depth))
                }
                out.append("</").append(node.nodeName).append('>')
            }
            Node.TEXT_NODE -> out.append(escapeXml(node.nodeValue, false))
            Node.CDATA_SECTION_NODE -> out.append("<![CDATA[").append(node.nodeValue).append("]]>")
            Node.COMMENT_NODE -> {
                if (!inline) out.append("  ".repeat(depth))
                out.append("<!--").append(node.nodeValue).append("-->")
            }
            Node.PROCESSING_INSTRUCTION_NODE -> {
                if (!inline) out.append("  ".repeat(depth))
                out.append("<?").append(node.nodeName)
                if (!node.nodeValue.isNullOrEmpty()) out.append(' ').append(node.nodeValue)
                out.append("?>")
            }
        }
    }

    private fun escapeXml(value: String, attribute: Boolean): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .let { if (attribute) it.replace("\"", "&quot;").replace("\n", "&#10;") else it }

    private class FormatException(message: String) : Exception(message)

    private sealed interface JsonValue {
        data class Object(val fields: List<Pair<String, JsonValue>>) : JsonValue
        data class Array(val values: List<JsonValue>) : JsonValue
        data class StringValue(val value: String) : JsonValue
        data class NumberValue(val value: String) : JsonValue
        data class Literal(val value: String) : JsonValue
    }

    private class JsonParser(private val source: String) {
        private var index = 0
        fun parse(): JsonValue {
            skipWhitespace()
            val value = parseValue()
            skipWhitespace()
            if (index != source.length) fail("第 ${index + 1} 个字符后有多余内容")
            return value
        }
        private fun parseValue(): JsonValue {
            skipWhitespace()
            if (index >= source.length) fail("内容不完整")
            return when (source[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> JsonValue.StringValue(parseString())
                '-', in '0'..'9' -> JsonValue.NumberValue(parseNumber())
                't' -> parseLiteral("true")
                'f' -> parseLiteral("false")
                'n' -> parseLiteral("null")
                else -> fail("第 ${index + 1} 个字符不是有效值")
            }
        }
        private fun parseObject(): JsonValue.Object {
            index++; skipWhitespace(); val fields = mutableListOf<Pair<String, JsonValue>>()
            if (take('}')) return JsonValue.Object(fields)
            while (true) {
                if (index >= source.length || source[index] != '"') fail("对象键必须是字符串")
                val key = parseString(); skipWhitespace()
                if (!take(':')) fail("对象键后缺少冒号")
                fields += key to parseValue(); skipWhitespace()
                if (take('}')) return JsonValue.Object(fields)
                if (!take(',')) fail("对象成员之间缺少逗号")
                skipWhitespace()
            }
        }
        private fun parseArray(): JsonValue.Array {
            index++; skipWhitespace(); val values = mutableListOf<JsonValue>()
            if (take(']')) return JsonValue.Array(values)
            while (true) {
                values += parseValue(); skipWhitespace()
                if (take(']')) return JsonValue.Array(values)
                if (!take(',')) fail("数组元素之间缺少逗号")
                skipWhitespace()
            }
        }
        private fun parseString(): String {
            if (!take('"')) fail("字符串必须以双引号开始")
            val out = StringBuilder()
            while (index < source.length) {
                when (val c = source[index++]) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (index >= source.length) fail("转义序列不完整")
                        when (val escaped = source[index++]) {
                            '"', '\\', '/' -> out.append(escaped)
                            'b' -> out.append('\b'); 'f' -> out.append('\u000C'); 'n' -> out.append('\n'); 'r' -> out.append('\r'); 't' -> out.append('\t')
                            'u' -> { if (index + 4 > source.length) fail("Unicode 转义不完整"); val hex = source.substring(index, index + 4); if (!hex.matches(Regex("[0-9a-fA-F]{4}"))) fail("Unicode 转义无效"); out.append(hex.toInt(16).toChar()); index += 4 }
                            else -> fail("不支持的转义序列")
                        }
                    }
                    else -> { if (c.code < 0x20) fail("字符串包含未转义控制字符"); out.append(c) }
                }
            }
            fail("字符串未闭合")
        }
        private fun parseNumber(): String {
            val start = index
            if (take('-') && index >= source.length) fail("数字不完整")
            if (index < source.length && source[index] == '0') { index++; if (index < source.length && source[index].isDigit()) fail("数字不能有前导零") }
            else { if (index >= source.length || !source[index].isDigit()) fail("数字无效"); while (index < source.length && source[index].isDigit()) index++ }
            if (take('.')) { if (index >= source.length || !source[index].isDigit()) fail("小数部分无效"); while (index < source.length && source[index].isDigit()) index++ }
            if (index < source.length && (source[index] == 'e' || source[index] == 'E')) { index++; if (index < source.length && (source[index] == '+' || source[index] == '-')) index++; if (index >= source.length || !source[index].isDigit()) fail("指数部分无效"); while (index < source.length && source[index].isDigit()) index++ }
            return source.substring(start, index)
        }
        private fun parseLiteral(expected: String): JsonValue { if (!source.startsWith(expected, index)) fail("无效值"); index += expected.length; return JsonValue.Literal(expected) }
        private fun skipWhitespace() { while (index < source.length && source[index].isWhitespace()) index++ }
        private fun take(c: Char): Boolean = if (index < source.length && source[index] == c) { index++; true } else false
        private fun fail(message: String): Nothing = throw FormatException(message)
    }

    private class JsonWriter {
        fun write(value: JsonValue): String = write(value, 0)
        private fun write(value: JsonValue, depth: Int): String = when (value) {
            is JsonValue.StringValue -> quote(value.value)
            is JsonValue.NumberValue -> value.value
            is JsonValue.Literal -> value.value
            is JsonValue.Array -> if (value.values.isEmpty()) "[]" else "[\n" + value.values.joinToString(",\n") { indent(depth + 1) + write(it, depth + 1) } + "\n" + indent(depth) + "]"
            is JsonValue.Object -> if (value.fields.isEmpty()) "{}" else "{\n" + value.fields.joinToString(",\n") { indent(depth + 1) + quote(it.first) + ": " + write(it.second, depth + 1) } + "\n" + indent(depth) + "}"
        }
        private fun indent(depth: Int) = "  ".repeat(depth)
        private fun quote(value: String): String = buildString { append('"'); value.forEach { c -> when (c) { '"' -> append("\\\""); '\\' -> append("\\\\"); '\b' -> append("\\b"); '\u000C' -> append("\\f"); '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t"); else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c) } }; append('"') }
    }
}
