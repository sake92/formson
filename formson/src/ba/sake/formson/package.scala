package ba.sake.formson

extension (formDataMap: Map[String, Seq[FormValue]]) {

  /** Parses `T` from decoded form data, where each key maps to its values: text, files and byte arrays.
    */
  def parseFormData[T]()(using rw: FormDataRW[T]): T =
    parsedOrThrow(rw.parse("", FormNode.root(formDataMap)))

  /** Like [[parseFormData]], but returns the errors instead of throwing a `ParsingException`. Exceptions are slow on
    * Scala.js and Scala Native, so this is the faster way to reject invalid forms there.
    */
  def parseFormDataEither[T]()(using rw: FormDataRW[T]): Either[Seq[ParseError], T] =
    parsedOrLeft(rw.parse("", FormNode.root(formDataMap)))
}

/** The value, or the errors thrown once, as a `ParsingException` */
private def parsedOrThrow[T](parsed: T | ParseFailure): T = parsed match
  case failure: ParseFailure => throw ParsingException(failure.errors)
  case value                 => value.asInstanceOf[T]

private def parsedOrLeft[T](parsed: T | ParseFailure): Either[Seq[ParseError], T] = parsed match
  case failure: ParseFailure => Left(failure.errors)
  case value                 => Right(value.asInstanceOf[T])

extension (rawFormData: String) {

  /** Decodes a raw `application/x-www-form-urlencoded` body: `a=1&b=x+y&b=%C4%87` gives `SeqMap("a" -> Seq(Str("1")),
    * "b" -> Seq(Str("x y"), Str("ć")))`, keys in the order they first appear. Pairs are split on `&` and then on the
    * first `=` before names and values are URL decoded; a pair without `=` has the empty value, and empty pairs are
    * skipped. Malformed UTF-8 is replaced by U+FFFD.
    *
    * @param maxParams
    *   The most pairs accepted, repeated names included. Each pair costs a map update, so this bounds the work an
    *   untrusted body can cause.
    * @throws InvalidFormDataException
    *   on a malformed percent escape (`%`, `%4`, `%ZZ`) or more than `maxParams` pairs
    */
  def parseFormDataMap(maxParams: Int = 1000): FormDataMap =
    require(maxParams >= 0, s"maxParams must not be negative, but was $maxParams")
    FormDataDecoder.decode(rawFormData, maxParams)

  /** Decodes a raw `application/x-www-form-urlencoded` body and parses `T` from it, like
    * `"p[number]=2&tags[]=a".parseFormData[Search]()`. See `parseFormDataMap` for how it is decoded.
    *
    * @param maxParams
    *   The most pairs accepted, repeated names included
    * @throws InvalidFormDataException
    *   on a malformed percent escape or more than `maxParams` pairs
    * @throws ParsingException
    *   when the form data doesn't fit `T`
    */
  def parseFormData[T](maxParams: Int = 1000)(using rw: FormDataRW[T]): T =
    parsedOrThrow(rw.parse("", FormNode.root(rawFormData.parseFormDataMap(maxParams))))

  /** Like [[parseFormData]], but returns the errors instead of throwing a `ParsingException`. Exceptions are slow on
    * Scala.js and Scala Native, so this is the faster way to reject invalid forms there.
    *
    * @param maxParams
    *   The most pairs accepted, repeated names included
    * @throws InvalidFormDataException
    *   on a malformed percent escape or more than `maxParams` pairs: the body can't be decoded at all
    */
  def parseFormDataEither[T](maxParams: Int = 1000)(using rw: FormDataRW[T]): Either[Seq[ParseError], T] =
    parsedOrLeft(rw.parse("", FormNode.root(rawFormData.parseFormDataMap(maxParams))))
}

extension [T](value: T)(using rw: FormDataRW[T]) {

  /** Serializes `T` to form data, in field declaration order. Keys and values are **not** URL encoded.
    *
    * @param options
    *   How to write sequences and nested objects
    */
  def toFormDataMap(options: WriteOptions = WriteOptions.default): FormDataMap =
    val out = FormDataWriter(options)
    rw.write("", value, out)
    out.result()

  /** Serializes `T` to an `application/x-www-form-urlencoded` body: UTF-8, a space as `+`, and only ASCII letters,
    * digits and `*-._` unescaped. A lone surrogate is written as U+FFFD.
    *
    * @param options
    *   How to write sequences and nested objects
    * @throws FormsonException
    *   when `value` holds a file or a byte array, which only `multipart/form-data` can hold
    */
  def toFormUrlEncoded(options: WriteOptions = WriteOptions.default): String =
    FormDataEncoder.encode(toFormDataMap(options))
}

/** How [[WriteOptions]] names sequence items: `tags[0]`, `tags` or `tags[]` */
enum SeqWriteMode:
  case Brackets, NoBrackets, EmptyBrackets

/** How [[WriteOptions]] names fields of nested objects: `p[number]` or `p.number` */
enum ObjWriteMode:
  case Brackets, Dots

/** Reads and writes the fields of a nested case class as if they were declared in the enclosing one, without a prefix:
  * `case class Signup(name: String, @flatten address: Address)` reads `name=Amira&street=Main&city=Sarajevo`.
  */
final class flatten extends scala.annotation.StaticAnnotation

/** Reads and writes a `Seq`, `List`, `Vector` or `Set` field as one value, its items joined with `separator`:
  * `@delimited(",") tags: Seq[String]` reads `tags=a,b,c`. Repeated keys are read too, and empty items are skipped.
  */
final class delimited(separator: String) extends scala.annotation.StaticAnnotation

/** Collects the form fields no other field reads, in a `Map[String, Seq[FormValue]]`, and writes them back. Keys are
  * relative to the object, like `utm_source` or `f.x`.
  */
final class other extends scala.annotation.StaticAnnotation

/** The key holding the case name of a sum type with fields, instead of `@type`: `@discriminator("kind") enum Filter` */
final class discriminator(name: String) extends scala.annotation.StaticAnnotation

/** Other names read for a case class field, or for a case of an enum or sum type, like the ones it had before a rename:
  * `@aliases("p") page: Int` reads `page=2` and `p=2`. Only the Scala name is written. They must be string literals.
  */
final class aliases(names: String*) extends scala.annotation.StaticAnnotation

/** The case of an enum or sum type that unknown case names are read as, instead of an error: with
  * `enum Sort { @fallback case Newest; case Price }`, `sort=bogus` reads as `Newest`. At most one per type. A missing
  * field is still missing.
  */
final class fallback extends scala.annotation.StaticAnnotation

/* exceptions */

/** Formson's exceptions have no stack trace: it would point into Formson, not at the cause, which the message names.
  * Recording it is also slow, especially on Scala Native, where a failed parse would cost hundreds of microseconds.
  */
sealed class FormsonException(msg: String) extends Exception(msg, null, true, false)

/** A raw form body that can't be decoded: a malformed percent escape, or too many params */
final class InvalidFormDataException private[formson] (msg: String) extends FormsonException(msg)

/** The form data doesn't fit the expected type. Reports up to 10 errors. */
final class ParsingException private[formson] (val errors: Seq[ParseError])
    extends FormsonException(errors.map(_.text).mkString("; "))

private[formson] object ParsingException {
  def apply(errors: Seq[ParseError]): ParsingException = new ParsingException(errors)
  def apply(error: ParseError): ParsingException = new ParsingException(Seq(error))
}

/** One problem in the form data: where (`path`, like `p.number` or `tags[1]`, empty for the whole form), what (`msg`,
  * like `expected Int, got "x"`), and the value found there, if any: a `String`, a `FormFile` or an `Array[Byte]`.
  */
case class ParseError(path: String, msg: String, value: Option[Any] = None) {

  /** "p.number: expected Int, got "x"" */
  def text: String = if path.isEmpty then msg else s"$path: $msg"
}
