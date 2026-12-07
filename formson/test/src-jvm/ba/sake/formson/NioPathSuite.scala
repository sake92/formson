package ba.sake.formson

import java.nio.file.{Path, Paths}
import scala.collection.immutable.SeqMap

case class FormWithNioPath(name: String, file: Path) derives FormDataRW

class NioPathSuite extends munit.FunSuite {

  test("derives FormDataRW for a case class with a java.nio.file.Path field") {
    val file = Paths.get("test.xml")
    val value = FormWithNioPath("x", file)
    val fdMap: FormDataMap = SeqMap(
      "name" -> Seq(FormValue.Str("x")),
      "file" -> Seq(FormValue.File(file))
    )
    assertEquals(value.toFormDataMap(), fdMap)
    assertEquals(fdMap.parseFormData[FormWithNioPath](), value)
  }

  test("URL is read and written, and shows an example in errors") {
    val url = java.net.URI("https://example.com/a?b=c").toURL
    assertEquals((url = url).toFormUrlEncoded().parseFormData[(url: java.net.URL)](), (url = url))
    val ex = intercept[ParsingException]("url=:::".parseFormData[(url: java.net.URL)]())
    assertEquals(ex.getMessage, """url: expected URL like 'https://example.com', got ":::"""")
  }
}
