package ba.sake.formson

/** How to write form data: start from [[WriteOptions.default]] and change what you need, e.g.
  * `WriteOptions.default.withSeqNoBrackets.withObjDots`.
  *
  *   - `seqWriteMode`: how sequence items are named, like `tags[0]`, `tags[]` or `tags`.
  *   - `objWriteMode`: how fields of nested objects are named, like `p[number]` or `p.number`.
  *
  * All of these styles are read, whatever the options.
  */
final class WriteOptions private (
    val seqWriteMode: SeqWriteMode,
    val objWriteMode: ObjWriteMode
) {
  // Not a case class, and the constructor is private, so new options can be added without breaking compatibility.

  def withSeqWriteMode(seqWriteMode: SeqWriteMode): WriteOptions = copy(seqWriteMode = seqWriteMode)
  def withObjWriteMode(objWriteMode: ObjWriteMode): WriteOptions = copy(objWriteMode = objWriteMode)

  def withSeqBrackets: WriteOptions = withSeqWriteMode(SeqWriteMode.Brackets)
  def withSeqNoBrackets: WriteOptions = withSeqWriteMode(SeqWriteMode.NoBrackets)
  def withSeqEmptyBrackets: WriteOptions = withSeqWriteMode(SeqWriteMode.EmptyBrackets)

  def withObjBrackets: WriteOptions = withObjWriteMode(ObjWriteMode.Brackets)
  def withObjDots: WriteOptions = withObjWriteMode(ObjWriteMode.Dots)

  private def copy(seqWriteMode: SeqWriteMode = seqWriteMode, objWriteMode: ObjWriteMode = objWriteMode) =
    new WriteOptions(seqWriteMode, objWriteMode)

  override def equals(other: Any): Boolean = other match {
    case o: WriteOptions => seqWriteMode == o.seqWriteMode && objWriteMode == o.objWriteMode
    case _               => false
  }

  override def hashCode: Int = (seqWriteMode, objWriteMode).##

  override def toString: String = s"WriteOptions(seqWriteMode = $seqWriteMode, objWriteMode = $objWriteMode)"
}

object WriteOptions {

  /** Brackets for sequences (`tags[0]`) and for nested objects (`p[number]`), as HTML forms usually name inputs */
  val default: WriteOptions = new WriteOptions(SeqWriteMode.Brackets, ObjWriteMode.Brackets)
}
