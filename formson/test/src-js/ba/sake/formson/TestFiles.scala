package ba.sake.formson

import scala.scalajs.js

object TestFiles {
  // not a real dom.File, tests only compare by reference
  def make(name: String): FormFile = js.Dynamic.literal(name = name).asInstanceOf[FormFile]
}
