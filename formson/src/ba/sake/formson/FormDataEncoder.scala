package ba.sake.formson

/** Encodes form data as `application/x-www-form-urlencoded`, like the WHATWG URL standard: text is written as UTF-8,
  * ASCII letters, digits and `*-._` are kept, a space is `+`, and every other byte is `%XX` with uppercase hex. A lone
  * surrogate, which has no UTF-8 form, is written as U+FFFD.
  *
  * It is the same on every platform: `URLEncoder` writes a lone surrogate as `?` on the JVM and Scala Native, and drops
  * it on Scala.js.
  */
private[formson] object FormDataEncoder {

  private val Hex = "0123456789ABCDEF"

  /** @throws FormsonException for a file or a byte array, which only `multipart/form-data` can hold */
  def encode(formDataMap: FormDataMap): String = {
    val out = new java.lang.StringBuilder
    var first = true
    formDataMap.foreach { (key, values) =>
      values.foreach { value =>
        val text = value match
          case FormValue.Str(text) => text
          case other =>
            throw FormsonException(s"Form field ${FormDataRW.quoted(key)} holds ${FormDataRW.describe(other)}, " +
              "which can't be URL encoded: use multipart/form-data")
        if first then first = false else out.append('&')
        component(key, out)
        out.append('=')
        component(text, out)
      }
    }
    out.toString
  }

  private def component(text: String, out: java.lang.StringBuilder): Unit = {
    val length = text.length
    var i = 0
    while i < length && kept(text.charAt(i)) do i += 1
    out.append(text, 0, i)
    while i < length do {
      val c = text.charAt(i)
      if kept(c) then out.append(c)
      else if c == ' ' then out.append('+')
      else if c < 0x80 then byte(c, out)
      else if c < 0x800 then {
        byte(0xc0 | (c >> 6), out)
        byte(0x80 | (c & 0x3f), out)
      } else if Character.isHighSurrogate(c) && i + 1 < length && Character.isLowSurrogate(text.charAt(i + 1)) then {
        val codePoint = Character.toCodePoint(c, text.charAt(i + 1))
        i += 1
        byte(0xf0 | (codePoint >> 18), out)
        byte(0x80 | ((codePoint >> 12) & 0x3f), out)
        byte(0x80 | ((codePoint >> 6) & 0x3f), out)
        byte(0x80 | (codePoint & 0x3f), out)
      } else {
        val char = if Character.isSurrogate(c) then '�' else c
        byte(0xe0 | (char >> 12), out)
        byte(0x80 | ((char >> 6) & 0x3f), out)
        byte(0x80 | (char & 0x3f), out)
      }
      i += 1
    }
  }

  private def kept(c: Char): Boolean =
    (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') ||
      c == '*' || c == '-' || c == '.' || c == '_'

  private def byte(b: Int, out: java.lang.StringBuilder): Unit =
    out.append('%').append(Hex.charAt(b >> 4)).append(Hex.charAt(b & 0xf))
}
