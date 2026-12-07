package ba.sake.formson

import java.util.concurrent.TimeUnit

import microbench.*

case class SumForm(a: Long, b: Long) derives FormDataRW
case class FormsonPage(number: Int, size: Int) derives FormDataRW
case class NestedForm(search: String, p: FormsonPage) derives FormDataRW
case class RepeatedForm(a: Seq[String]) derives FormDataRW

/** Measures Formson on decoded form data: `parse` reads it into a case class, `write` writes that value back. Shapes
  * are flat keys (small and large numbers), dotted and bracketed nesting, indexed (`a[1]`, `a[0]`) and empty-bracket
  * (`a[]`) sequences.
  */
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
class FormsonBenchmark {

  @Param(Array("flat", "flat_large", "nested_dot", "nested_bracket", "indexed", "repeated"))
  var shape: String = ""

  private var form: FormDataMap = textForm()
  private var read: FormDataMap => AnyRef = compiletime.uninitialized
  private var writeValue: () => AnyRef = compiletime.uninitialized

  @Setup def prepare(): Unit = shape match {
    case "flat" =>
      form = textForm("a" -> Seq("13"), "b" -> Seq("42"))
      read = _.parseFormData[SumForm]()
    case "flat_large" =>
      form = textForm("a" -> Seq("13742"), "b" -> Seq("987654321"))
      read = _.parseFormData[SumForm]()
    case "nested_dot" =>
      form = textForm("search" -> Seq("text"), "p.number" -> Seq("3"), "p.size" -> Seq("50"))
      read = _.parseFormData[NestedForm]()
    case "nested_bracket" =>
      form = textForm("search" -> Seq("other"), "p[number]" -> Seq("4"), "p[size]" -> Seq("20"))
      read = _.parseFormData[NestedForm]()
    case "indexed" =>
      form = textForm("a[1]" -> Seq("one"), "a[0]" -> Seq("zero"))
      read = _.parseFormData[RepeatedForm]()
    case _ =>
      form = textForm("a[]" -> Seq("abc", "def"))
      read = _.parseFormData[RepeatedForm]()
  }

  @Setup def prepareWrite(): Unit = read(form) match {
    case v: SumForm      => writeValue = () => v.toFormDataMap()
    case v: NestedForm   => writeValue = () => v.toFormDataMap()
    case v: RepeatedForm => writeValue = () => v.toFormDataMap()
  }

  @Benchmark def parse(): AnyRef = read(form)

  @Benchmark def write(): AnyRef = writeValue()
}
