package ba.sake.formson

object TestFiles {
  def make(name: String): FormFile = java.nio.file.Paths.get(name)
}
