package ba.sake.formson

class FallbackSuite extends munit.FunSuite {
  import FallbackSuite.*

  test("an unknown enum case is read as the @fallback case") {
    assertEquals("sort=bogus".parseFormData[(sort: Sort)](), (sort = Sort.Newest))
    assertEquals("sort=".parseFormData[(sort: Sort)](), (sort = Sort.Newest))
    assertEquals("sort=Price".parseFormData[(sort: Sort)](), (sort = Sort.Price))
    assertEquals("sort=cost".parseFormData[(sort: Sort)](), (sort = Sort.Price))
    assertEquals("s=x&s=Price".parseFormData[(s: Seq[Sort])](), (s = Seq(Sort.Newest, Sort.Price)))
    assertEquals((sort = Sort.Newest).toFormUrlEncoded(), "sort=Newest")
  }

  test("a missing, repeated or nested value, or a file, is still an error, and a default is still used") {
    def errors(form: String) = form.parseFormDataEither[(sort: Sort)]().left.map(_.map(_.text))
    assertEquals(errors(""), Left(Seq("sort: missing")))
    assertEquals(errors("sort=a&sort=b"), Left(Seq("sort: expected one value, got 2 values")))
    assert(errors("sort.x=a").isLeft)
    val bytes = Map("sort" -> Seq(FormValue.ByteArray(Array[Byte](1)))).parseFormDataEither[(sort: Sort)]()
    assertEquals(bytes.left.map(_.map(_.text)), Left(Seq("sort: expected Sort, got bytes")))
    assertEquals("".parseFormData[WithDefault](), WithDefault(Sort.Price))
    assertEquals("sort=bogus".parseFormData[WithDefault](), WithDefault(Sort.Newest))
  }

  test("an unknown sum type case is read as the @fallback case, with its fields") {
    assertEquals(
      "@type=x&note=n&a=1".parseFormData[Hook](),
      Hook.Unknown("n", Map("a" -> Seq(FormValue.Str("1"))))
    )
    assertEquals("@type=Push&branch=b".parseFormData[Hook](), Hook.Push("b"))
    assertEquals("kind=x".parseFormData[FallbackShape](), NoShape)
    assertEquals("a=1".parseFormDataEither[Hook](), Left(Seq(ParseError("@type", "missing"))))
    assertEquals("@type=Push".parseFormDataEither[Hook](), Left(Seq(ParseError("branch", "missing"))))
  }

  test("@fallback is checked at compile time") {
    val two = compileErrors("""
      enum E derives FormDataRW:
        @fallback case A
        @fallback case B
    """)
    assert(two.contains("Only one @fallback case is allowed in E: A, B"), two)
    val field = compileErrors("""case class A(@fallback x: Int = 1) derives FormDataRW""")
    assert(field.contains("@fallback goes on a case of an enum or sum type, not on a field: A.x"), field)
  }
}

object FallbackSuite {
  enum Sort derives FormDataRW:
    @fallback case Newest
    @aliases("cost") case Price

  case class WithDefault(sort: Sort = Sort.Price) derives FormDataRW

  enum Hook derives FormDataRW:
    case Push(branch: String)
    @fallback case Unknown(note: String = "", @other rest: Map[String, Seq[FormValue]])

  @discriminator("kind") sealed trait FallbackShape derives FormDataRW
  case class FallbackCircle(r: Int) extends FallbackShape
  @fallback case object NoShape extends FallbackShape
}
