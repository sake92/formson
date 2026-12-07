package ba.sake.formson

import java.util.concurrent.TimeUnit

import microbench.*

enum BenchFilter derives FormDataRW:
  case Range(min: Int, max: Int)
  case Exact(value: String)
  case All

case class BenchPaging(page: Int = 1, size: Int = 20) derives FormDataRW
case class MapForm(filter: Map[String, String]) derives FormDataRW
case class FlattenForm(q: String, @flatten paging: BenchPaging) derives FormDataRW
case class DelimitedForm(@delimited(",") tags: Seq[String]) derives FormDataRW
case class OtherForm(q: String, @other rest: Map[String, Seq[FormValue]]) derives FormDataRW

/** Measures the derivation features on decoded form data: `parse` reads it, `write` writes the value back. Shapes are a
  * sum type picked by `@type`, a `Map[String, V]` field, a `@flatten` field, a `@delimited` list, an `@other` field
  * collecting unknown keys, and empty values that fall back to the defaults.
  */
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
class FormsonFeaturesBenchmark {

  @Param(Array("sum_type", "map", "flatten", "delimited", "other", "empty_default"))
  var shape: String = ""

  private var form: FormDataMap = textForm()
  private var read: FormDataMap => AnyRef = compiletime.uninitialized
  private var writeValue: () => AnyRef = compiletime.uninitialized

  private def use[T <: AnyRef: FormDataRW](f: FormDataMap): Unit = {
    form = f
    read = _.parseFormData[T]()
    val value = f.parseFormData[T]()
    writeValue = () => value.toFormDataMap()
  }

  @Setup def prepare(): Unit = shape match {
    case "sum_type" =>
      use[BenchFilter](textForm("@type" -> Seq("Range"), "min" -> Seq("1"), "max" -> Seq("5")))
    case "map" =>
      use[MapForm](
        textForm("filter[status]" -> Seq("open"), "filter.owner" -> Seq("me"), "filter[label]" -> Seq("bug"))
      )
    case "flatten" =>
      use[FlattenForm](textForm("q" -> Seq("scala"), "page" -> Seq("2"), "size" -> Seq("50")))
    case "delimited" =>
      use[DelimitedForm](textForm("tags" -> Seq("scala,http,form")))
    case "other" =>
      use[OtherForm](textForm("q" -> Seq("scala"), "utm_source" -> Seq("mail", "web"), "ref" -> Seq("")))
    case _ =>
      use[BenchPaging](textForm("page" -> Seq(""), "size" -> Seq("")))
  }

  @Benchmark def parse(): AnyRef = read(form)

  @Benchmark def write(): AnyRef = writeValue()
}
