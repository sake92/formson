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
    assertEquals(fdMap.parseFormDataMap[FormWithNioPath], value)
  }
}
