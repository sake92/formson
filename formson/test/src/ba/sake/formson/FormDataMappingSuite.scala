package ba.sake.formson

class FormDataMappingSuite extends munit.FunSuite {

  enum Bar:
    case A, B

  given FormDataRW[Bar] = FormDataRW[String].bimap(Bar.valueOf)(_.toString)

  case class Foo(bar: Bar)

  test("bimap FormDataRW read") {
    given FormDataRW[Foo] = FormDataRW.derived
    assertEquals(Map("bar" -> Seq("A")).parseFormData[Foo](), Foo(Bar.A))
  }

  test("bimap FormDataRW write") {
    given FormDataRW[Foo] = FormDataRW.derived
    assertEquals(Foo(Bar.B).toFormDataMap().texts, Map("bar" -> Seq("B")))
  }

  test("bimap reports an exception thrown by read at the value's path") {
    given FormDataRW[Foo] = FormDataRW.derived
    val ex = intercept[ParsingException](Map("bar" -> Seq("C")).parseFormData[Foo]())
    assertEquals(ex.errors.map(e => (e.path, e.value)), Seq(("bar", Some("C"))))
  }

  test("withDefault FormDataRW") {
    given FormDataRW[Bar] = FormDataRW[String].bimap(Bar.valueOf)(_.toString).withDefault(Bar.A)
    given FormDataRW[Foo] = FormDataRW.derived
    assertEquals(Map.empty[String, Seq[String]].parseFormData[Foo](), Foo(Bar.A))
  }

  case class Email(value: String)
  given FormDataRW[Email] =
    FormDataRW[String].emap(s => Either.cond(s.contains("@"), Email(s), "must contain @"))(_.value)

  case class Contact(email: Email, cc: Seq[Email] = Seq.empty) derives FormDataRW

  test("emap FormDataRW") {
    assertEquals(
      Map("email" -> Seq("a@b.ba"), "cc[0]" -> Seq("c@d.ba")).parseFormData[Contact](),
      Contact(Email("a@b.ba"), Seq(Email("c@d.ba")))
    )
    assertEquals(Contact(Email("a@b.ba")).toFormDataMap().texts, Map("email" -> Seq("a@b.ba")))

    val ex = intercept[ParsingException] {
      Map("email" -> Seq("nope"), "cc[0]" -> Seq("c@d.ba"), "cc[1]" -> Seq("bad")).parseFormData[Contact]()
    }
    assertEquals(
      ex.errors,
      Seq(
        ParseError("email", "must contain @, got \"nope\"", Some("nope")),
        ParseError("cc[1]", "must contain @, got \"bad\"", Some("bad"))
      )
    )
  }

  test("emap does not catch an exception thrown by read") {
    case class Port(value: Int) { require(value > 0, "port must be positive") }
    given FormDataRW[Port] = FormDataRW[Int].emap(i => Right(Port(i)))(_.value)
    case class Server(port: Port) derives FormDataRW
    val ex = intercept[IllegalArgumentException](Map("port" -> Seq("-1")).parseFormData[Server]())
    assertEquals(ex.getMessage, "requirement failed: port must be positive")
  }

  case class UserId(value: Int)
  given FormDataRW[UserId] = FormDataRW[Int].bimap(UserId(_))(_.value).withName("UserId").withExample("42")
  case class UserQuery(id: UserId, from: java.time.LocalDate = java.time.LocalDate.MIN) derives FormDataRW

  test("withName and withExample describe type errors") {
    assertEquals(Map("id" -> Seq("7")).parseFormData[UserQuery]().id, UserId(7))

    val invalid = intercept[ParsingException](Map("id" -> Seq("x")).parseFormData[UserQuery]())
    assertEquals(invalid.errors, Seq(ParseError("id", "expected UserId like '42', got \"x\"", Some("x"))))

    val wrongShape = intercept[ParsingException](Map("id.a" -> Seq("1")).parseFormData[UserQuery]())
    assertEquals(wrongShape.errors, Seq(ParseError("id", "expected UserId like '42', got an object")))
  }

  test("withExample replaces a built-in example") {
    given FormDataRW[java.time.LocalDate] = FormDataRW[java.time.LocalDate].withExample("2025-12-31")
    case class Range(from: java.time.LocalDate) derives FormDataRW
    val ex = intercept[ParsingException](Map("from" -> Seq("31.12.2025")).parseFormData[Range]())
    assertEquals(
      ex.errors,
      Seq(ParseError("from", "expected LocalDate like '2025-12-31', got \"31.12.2025\"", Some("31.12.2025")))
    )
  }

  test("withName keeps messages chosen with emap") {
    given FormDataRW[Email] =
      FormDataRW[String]
        .emap(s => Either.cond(s.contains("@"), Email(s), "must contain @"))(_.value)
        .withName("Email")
    case class Signup(email: Email) derives FormDataRW
    val ex = intercept[ParsingException](Map("email" -> Seq("nope")).parseFormData[Signup]())
    assertEquals(ex.errors, Seq(ParseError("email", "must contain @, got \"nope\"", Some("nope"))))
  }

  test("derived enums name themselves in type errors") {
    val ex = intercept[ParsingException](Map("color.x" -> Seq("Red")).parseFormData[FormEnum]())
    assertEquals(ex.errors, Seq(ParseError("color", "expected Color, got an object")))
  }
}
