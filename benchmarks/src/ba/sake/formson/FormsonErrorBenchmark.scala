package ba.sake.formson

import java.util.concurrent.TimeUnit

import microbench.*

/** Measures failed parses, which collect every error: invalid values, missing keys, and repeated values for a single
  * value. `parse` throws a `ParsingException`, `parseEither` returns the errors.
  */
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
class FormsonErrorBenchmark {

  @Param(Array("invalid", "missing", "repeated"))
  var shape: String = ""

  private var form: FormDataMap = textForm()

  @Setup def prepare(): Unit = form = shape match {
    case "invalid" => textForm("a" -> Seq("x"), "b" -> Seq("y"))
    case "missing" => textForm()
    case _         => textForm("a" -> Seq("1", "2"), "b" -> Seq("3", "4"))
  }

  @Benchmark def parse(): AnyRef =
    try form.parseFormData[SumForm]()
    catch case e: ParsingException => e.errors

  @Benchmark def parseEither(): AnyRef = form.parseFormDataEither[SumForm]()
}
