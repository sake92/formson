package ba.sake.formson

import scala.collection.immutable.SeqMap

/** Text-only form data, as a urlencoded body or a multipart form without files decodes */
def textForm(entries: (String, Seq[String])*): FormDataMap =
  SeqMap.from(entries.map((key, values) => key -> values.map(FormValue.Str(_))))
