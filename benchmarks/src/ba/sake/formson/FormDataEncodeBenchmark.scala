package ba.sake.formson

import java.util.concurrent.TimeUnit

import microbench.*

/** Measures writing a value to a urlencoded body: plain, spaced, non-ASCII, reserved and emoji text. */
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
class FormDataEncodeBenchmark {

  @Param(Array("scala", "hello world", "café au lait", "a&b=c/d?e", "😀😀"))
  var text: String = ""

  @Benchmark def encode(): AnyRef = (q = text, page = 2).toFormUrlEncoded()
}
