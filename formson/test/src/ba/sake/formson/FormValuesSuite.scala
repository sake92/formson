package ba.sake.formson

import java.nio.charset.StandardCharsets
import scala.collection.immutable.SeqMap

/** What only form data has: files and byte arrays, as a multipart form holds them */
class FormValuesSuite extends munit.FunSuite {

  private val file = TestFiles.make("test.xml")
  private val other = TestFiles.make("other.xml")
  private val bytes = "hello".getBytes(StandardCharsets.UTF_8)

  private val multipart: FormDataMap = SeqMap(
    "name" -> Seq(FormValue.Str("Amira")),
    "file" -> Seq(FormValue.File(file)),
    "bytes" -> Seq(FormValue.ByteArray(bytes)),
    "attachments" -> Seq(FormValue.File(file), FormValue.File(other))
  )

  test("files and byte arrays are read") {
    val value = multipart.parseFormData[FormFiles]()
    assertEquals(value.name, "Amira")
    assert(value.file eq file)
    assert(value.bytes eq bytes)
    assertEquals(value.avatar, None)
    assertEquals(value.attachments, Seq(file, other))
  }

  test("files and byte arrays are written") {
    val value = FormFiles("Amira", file, bytes, Some(other), Seq(file))
    assertEquals(
      value.toFormDataMap(),
      SeqMap(
        "name" -> Seq(FormValue.Str("Amira")),
        "file" -> Seq(FormValue.File(file)),
        "bytes" -> Seq(FormValue.ByteArray(bytes)),
        "avatar[0]" -> Seq(FormValue.File(other)),
        "attachments[0]" -> Seq(FormValue.File(file))
      )
    )
    assertEquals(value.toFormDataMap().parseFormData[FormFiles]().avatar, Some(other))
  }

  test("an empty file input, sent as empty text, is a missing optional file") {
    val input = multipart.updated("avatar", Seq(FormValue.Str("")))
    assertEquals(input.parseFormData[FormFiles]().avatar, None)
  }

  test("a value of the wrong kind is an error that names it") {
    val ex = intercept[ParsingException] {
      SeqMap(
        "name" -> Seq(FormValue.File(file)),
        "file" -> Seq(FormValue.Str("test.xml")),
        "bytes" -> Seq(FormValue.File(file)),
        "attachments" -> Seq(FormValue.File(file), FormValue.ByteArray(bytes))
      ).parseFormData[FormFiles]()
    }
    assertEquals(
      ex.getMessage,
      """name: expected String, got a file; file: expected file, got "test.xml"; bytes: expected bytes, got a file; """ +
        "attachments[1]: expected file, got bytes"
    )
    assert(ex.errors.head.value.exists(_.asInstanceOf[AnyRef] eq file.asInstanceOf[AnyRef]))
  }

  test("missing files are reported like any missing field") {
    val ex = intercept[ParsingException](Map("name" -> Seq("x")).parseFormData[FormFiles]())
    assertEquals(ex.getMessage, "file: missing; bytes: missing")
  }

  test("@other keeps unknown files") {
    val input: FormDataMap = SeqMap("title" -> Seq(FormValue.Str("t")), "extra" -> Seq(FormValue.File(file)))
    val value = input.parseFormData[Upload]()
    assertEquals(value.rest, Map("extra" -> Seq(FormValue.File(file))))
    assertEquals(value.toFormDataMap(), input)
  }

  test("@delimited reads only text") {
    val ex = intercept[ParsingException](SeqMap("tags" -> Seq(FormValue.File(file))).parseFormData[Tagged]())
    assertEquals(ex.getMessage, "tags[0]: expected String, got a file")
  }

  test("a file or byte array can't be URL encoded") {
    val ex = intercept[FormsonException](FormFiles("x", file, bytes, None, Nil).toFormUrlEncoded())
    assertEquals(
      ex.getMessage,
      "Form field \"file\" holds a file, which can't be URL encoded: use multipart/form-data"
    )
  }

  test("objects and sequences are written with brackets by default") {
    val value = FormNestedSeq("text", Seq(Page(3, 50), Page(4, 60)))
    assertEquals(
      value.toFormDataMap().texts,
      Map(
        "search" -> Seq("text"),
        "pages[0][number]" -> Seq("3"),
        "pages[0][size]" -> Seq("50"),
        "pages[1][number]" -> Seq("4"),
        "pages[1][size]" -> Seq("60")
      )
    )
    assertEquals(value.toFormDataMap().parseFormData[FormNestedSeq](), value)
    assertEquals(value.toFormDataMap(WriteOptions.default.withObjDots).keys.toSeq(1), "pages[0].number")
  }

  test("form data keeps the order of its keys") {
    val raw = "z=1&a=2&m=3&z=4&b=5&c=6"
    assertEquals(raw.parseFormDataMap().keys.toSeq, Seq("z", "a", "m", "b", "c"))
    val rest = s"title=t&$raw".parseFormData[Upload]().rest
    assertEquals(rest.keys.toSeq, Seq("z", "a", "m", "b", "c"))
  }
}
