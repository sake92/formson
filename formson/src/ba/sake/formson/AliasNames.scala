package ba.sake.formson

import scala.quoted.*

/** Reads `@aliases` at derivation time */
private[formson] object AliasNames {

  /** The names in the `@aliases` of the first of `symbols` that has it, empty without one. `owner` names the annotated
    * definition in errors. They must be distinct string literals, at least one, and none equal to `name`.
    */
  def of(using Quotes)(symbols: List[quotes.reflect.Symbol], name: String, owner: String): List[String] = {
    import quotes.reflect.*
    val annotation = TypeRepr.of[aliases].typeSymbol
    symbols.iterator.filter(!_.isNoSymbol).flatMap(_.getAnnotation(annotation)).nextOption() match
      case None => Nil
      case Some(tree) =>
        def notLiterals = report.errorAndAbort(s"@aliases of $owner must be string literals", tree.pos)
        val names = tree match
          case Apply(_, List(args)) =>
            args.asExprOf[Seq[String]] match
              case Varargs(values) => values.toList.map(_.value.getOrElse(notLiterals))
              case _               => notLiterals
          case _ => notLiterals
        if names.isEmpty then report.errorAndAbort(s"@aliases of $owner needs at least one alias", tree.pos)
        val all = name :: names
        all.diff(all.distinct).headOption.foreach { repeated =>
          report.errorAndAbort(s"@aliases of $owner repeats the name '$repeated'", tree.pos)
        }
        names
  }

  /** The aliases of field `param`, checked to be readable as keys */
  def ofField(using Quotes)(param: quotes.reflect.Symbol, owner: String): List[String] = {
    import quotes.reflect.*
    val names = of(List(param), param.name, owner)
    names.find(!KeyScanner.isFieldName(_)).foreach { invalid =>
      report.errorAndAbort(
        s"@aliases name ${FormDataRW.quoted(invalid)} of $owner must be a name, without '.', '[', ']'"
      )
    }
    names
  }
}

/** The simple enum `inner`, also reading its cases by their aliases, and any other text as the `fallback` case. Files
  * and bytes are never case names, so they are reported as `inner` reports them.
  *
  * @param labels
  *   The case name of each alias
  * @param fallback
  *   The name of the `@fallback` case, or null
  */
private[formson] final class CaseNamesRW[T](inner: FormDataRW[T], labels: Map[String, String], fallback: String | Null)
    extends FormDataRW[T] {

  def parse(path: String, node: FormNode): T | ParseFailure = {
    val value: FormValue | Null = node match
      case v: ValueNode                => v.value
      case s: SeqNode if s.length == 1 => s.valueAt(0)
      case _                           => null
    value match
      case FormValue.Str(text) =>
        inner.parse(path, ValueNode(FormValue.Str(labels.getOrElse(text, text)))) match
          // one text value is rejected only when it isn't the name of a case
          case _: ParseFailure if fallback != null => inner.parse(path, ValueNode(FormValue.Str(fallback)))
          case result                              => result
      case _ => inner.parse(path, node)
  }

  def write(key: String, value: T, out: FormDataWriter): Unit = inner.write(key, value, out)
  def typeName: String = inner.typeName
}

private[formson] object CaseNamesRW {
  def of[T](inner: FormDataRW[T], labels: Map[String, String], fallback: String | Null): FormDataRW[T] =
    if labels.isEmpty && fallback == null then inner else new CaseNamesRW(inner, labels, fallback)
}
