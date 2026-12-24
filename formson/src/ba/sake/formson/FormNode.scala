package ba.sake.formson

/** A read-only view of form data, as FormDataRW instances read it. Keys with nested segments (`a.b`, `a[0]`) are parsed
  * into a tree by FormsonParser; a map with only flat keys is read in place, without copying.
  */
private[formson] sealed abstract class FormNode

private[formson] object FormNode {

  def root(formDataMap: Map[String, Seq[FormValue]]): ObjNode =
    if formDataMap.keysIterator.forall(isFlatKey) then FlatObjNode(formDataMap)
    else FormsonParser.parse(formDataMap)

  /** Whether `node` has no value: no values at all, or only one empty text (`page=`, `tags[]=`), as an empty form input
    * sends. A field with a default reads it as missing.
    */
  def isEmpty(node: FormNode): Boolean = node match
    case v: ValueNode => isEmptyValue(v.value)
    case s: SeqNode =>
      s.length match
        case 0 => true
        case 1 =>
          val value = s.valueAt(0)
          value != null && isEmptyValue(value)
        case _ => false
    case _: ObjNode => false

  private def isEmptyValue(value: FormValue): Boolean = value match
    case FormValue.Str(text) => text.isEmpty
    case _                   => false

  /** The same as `KeyScanner.isFieldName`, but written out: every parse checks every key here, and calling it instead
    * made parsing `@flatten` classes and sum types slower on the JVM.
    */
  private def isFlatKey(key: String): Boolean =
    key.nonEmpty && key.forall(KeyScanner.isNameChar) && KeyScanner.index(key) == KeyScanner.NotAnIndex
}

private[formson] final class ValueNode(val value: FormValue) extends FormNode

private[formson] abstract class SeqNode extends FormNode {
  def length: Int
  def apply(i: Int): FormNode

  /** The simple value at `i`, or null when that item is an object or a sequence */
  def valueAt(i: Int): FormValue | Null
}

private[formson] abstract class ObjNode extends FormNode {
  def get(name: String): FormNode | Null
  def contains(name: String): Boolean
  def names: Iterable[String]
}

/** `obj` without its `name`, like a sum type's case without the discriminator */
private[formson] final class ObjWithout(obj: ObjNode, name: String) extends ObjNode {
  def get(n: String): FormNode | Null = if n == name then null else obj.get(n)
  def contains(n: String): Boolean = n != name && obj.contains(n)
  def names: Iterable[String] = obj.names.filter(_ != name)
}

/** The values of one key, read in place */
private[formson] final class ValuesNode(values: Seq[FormValue]) extends SeqNode {
  private var indexed: IndexedSeq[FormValue] | Null = null

  def length: Int = values.length
  def apply(i: Int): FormNode = ValueNode(valueAt(i).nn)
  def valueAt(i: Int): FormValue | Null =
    if i == 0 then values.head
    else {
      if indexed == null then indexed = values.toIndexedSeq
      indexed.nn(i)
    }
}

/** A map with only flat keys, read in place */
private[formson] final class FlatObjNode(formDataMap: Map[String, Seq[FormValue]]) extends ObjNode {
  def get(name: String): FormNode | Null =
    val values = formDataMap.getOrElse(name, null)
    if values == null then null else ValuesNode(values)
  def contains(name: String): Boolean = formDataMap.contains(name)
  def names: Iterable[String] = formDataMap.keys
}
