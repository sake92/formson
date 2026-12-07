package ba.sake.formson

import scala.collection.immutable.SeqMap

/** One value of a form field: text, an uploaded file, or raw bytes */
enum FormValue {
  case Str(value: String)
  case File(value: FormFile)
  case ByteArray(value: Array[Byte])
}

/** Decoded form data: each key maps to its values, keys in insertion order. Keys and values are not URL encoded. */
type FormDataMap = SeqMap[String, Seq[FormValue]]
