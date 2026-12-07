package ba.sake.formson

import scala.collection.immutable.SeqMap

/** Text-only form data, as plain maps: most tests need no files */
given Conversion[Map[String, Seq[String]], FormDataMap] = texts =>
  SeqMap.from(texts.iterator.map((key, values) => key -> values.map(FormValue.Str(_))))

extension (formDataMap: Map[String, Seq[FormValue]]) {

  /** The text values; a test that writes files compares them on its own */
  def texts: Map[String, Seq[String]] =
    formDataMap.map((key, values) =>
      key -> values.map {
        case FormValue.Str(text) => text
        case other               => throw AssertionError(s"$key holds $other, not text")
      }
    )
}

/** `texts` as form data, where a plain map literal would be typed as form data and fail */
def form(texts: Map[String, Seq[String]]): FormDataMap = texts
