package ba.sake.formson.bincompat

import java.time.LocalDate
import ba.sake.formson.*

/* Compiled against the last Formson release only (see deder.pkl), so every derived instance and every call below is
 * bytecode from that release. The bincompat-test module runs it with the current Formson. */

enum Color derives FormDataRW:
  case Red, Blue

case class Paging(page: Int = 1, size: Int = 20) derives FormDataRW

case class Search(
    q: String,
    color: Option[Color],
    since: Option[LocalDate],
    @delimited(",") tags: Seq[String],
    ids: Set[Int],
    counts: Map[String, Int],
    @flatten paging: Paging,
    @other rest: Map[String, Seq[FormValue]]
) derives FormDataRW

case class Box[A](value: A, label: String = "box")
object Box {
  given FormDataRW[Box[Int]] = FormDataRW.derived
}

enum Filter derives FormDataRW:
  case Range(min: Int, max: Int = 100)
  case All

@discriminator("kind")
sealed trait Shape derives FormDataRW
case class Circle(r: Int) extends Shape
case object Dot extends Shape

case class Email(value: String)
object Email {
  given FormDataRW[Email] = FormDataRW[String]
    .emap(s => Either.cond(s.contains("@"), Email(s), "must contain @"))(_.value)
    .withName("Email")
    .withExample("a@b.c")
}

case class Upload(title: String, data: Array[Byte]) derives FormDataRW

final case class Check(name: String, expected: Any, run: () => Any)

object Checks {

  private def errors(parse: => Any): List[String] =
    try {
      parse
      Nil
    } catch { case e: ParsingException => e.errors.map(_.text).toList }

  private val form = "q=x&color=Red&since=2024-01-31&tags=a%2Cb&ids%5B0%5D=1&counts.a=2&page=3&size=20&utm=y"
  private val search = Search(
    "x",
    Some(Color.Red),
    Some(LocalDate.of(2024, 1, 31)),
    Seq("a", "b"),
    Set(1),
    Map("a" -> 2),
    Paging(3),
    Map("utm" -> Seq(FormValue.Str("y")))
  )

  val all: List[Check] = List(
    Check("product: read", search, () => form.parseFormData[Search]()),
    Check(
      "product: write",
      form
        .replace("color=", "color%5B0%5D=")
        .replace("since=", "since%5B0%5D=")
        .replace("counts.a=", "counts%5Ba%5D="),
      () => search.toFormUrlEncoded()
    ),
    Check(
      "product: errors",
      Left(Seq(ParseError("q", "missing"), ParseError("page", "expected Int, got \"x\"", Some("x")))),
      () => "page=x".parseFormDataEither[Search]()
    ),
    Check("generic product", Box(1), () => "value=1".parseFormData[Box[Int]]()),
    Check("simple enum", (c = Color.Blue), () => "c=Blue".parseFormData[(c: Color)]()),
    Check(
      "simple enum: errors",
      List("""c: expected one of "Red", "Blue", got "red" (did you mean "Red"?)"""),
      () => errors("c=red".parseFormData[(c: Color)]())
    ),
    Check("enum with fields: read", Filter.Range(1), () => "@type=Range&min=1".parseFormData[Filter]()),
    Check("enum with fields: write", "%40type=All", () => (Filter.All: Filter).toFormUrlEncoded()),
    Check("sealed trait: read", Circle(2), () => "kind=Circle&r=2".parseFormData[Shape]()),
    Check("sealed trait: write", "kind=Dot", () => (Dot: Shape).toFormUrlEncoded()),
    Check("named tuple", "a=1&b=x", () => (a = 1, b = "x").toFormUrlEncoded()),
    Check("union: read", (id = true), () => "id=true".parseFormData[(id: Int | Boolean)]()),
    Check("union: write", "id=5", () => (id = 5: Int | Boolean).toFormUrlEncoded()),
    Check("literal", (v = "v1"), () => "v=v1".parseFormData[(v: "v1" | "v2")]()),
    Check(
      "custom instance",
      List("""e: must contain @, got "x""""),
      () => errors("e=x".parseFormData[(e: Email)]())
    ),
    Check(
      "bytes",
      List(1, 2),
      () =>
        Map("title" -> Seq(FormValue.Str("t")), "data" -> Seq(FormValue.ByteArray(Array[Byte](1, 2))))
          .parseFormData[Upload]()
          .data
          .toList
    ),
    Check(
      "write options",
      Map(
        "p[page]" -> Seq(FormValue.Str("1")),
        "p[size]" -> Seq(FormValue.Str("20")),
        "s" -> Seq(FormValue.Str("a"), FormValue.Str("b"))
      ),
      () =>
        (p = Paging(), s = Seq("a", "b")).toFormDataMap(
          WriteOptions.default.withSeqWriteMode(SeqWriteMode.NoBrackets).withObjWriteMode(ObjWriteMode.Brackets)
        )
    ),
    Check("decode", Map("a" -> Seq(FormValue.Str("1"), FormValue.Str("2"))), () => "a=1&a=2".parseFormDataMap())
  )
}
