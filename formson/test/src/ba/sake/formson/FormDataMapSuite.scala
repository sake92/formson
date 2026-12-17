package ba.sake.formson

class FormDataMapSuite extends munit.FunSuite {

  test("a Map reads any keys, with dots or brackets") {
    assertEquals(
      "filter.status=open&filter[owner]=me&counts[Red]=2&counts.Blue=3".parseFormData[FormMap](),
      FormMap(Map("status" -> "open", "owner" -> "me"), Map("Red" -> 2, "Blue" -> 3))
    )
  }

  test("a missing or empty Map is empty") {
    assertEquals("".parseFormData[FormMap](), FormMap(Map.empty, Map.empty))
    assertEquals("filter=&counts[]=".parseFormData[FormMap](), FormMap(Map.empty, Map.empty))
  }

  test("Map values can be objects, sequences and options") {
    type Values = (pages: Map[String, Page], tags: Map[String, Seq[Int]], opt: Map[String, Option[Int]])
    val query = "pages.a.number=1&pages.a.size=10&tags.x[]=1&tags.x[]=2&tags[y]=3&opt.n=&opt.m=4"
    assertEquals(
      query.parseFormData[Values](),
      (
        pages = Map("a" -> Page(1, 10)),
        tags = Map("x" -> Seq(1, 2), "y" -> Seq(3)),
        opt = Map("n" -> None, "m" -> Some(4))
      )
    )
  }

  test("a top-level Map reads every param") {
    assertEquals("a=1&b=2".parseFormData[Map[String, Int]](), Map("a" -> 1, "b" -> 2))
  }

  test("errors of values are all reported, at the key") {
    val ex = intercept[ParsingException](
      "counts.Red=x&counts.Green=1&counts.Blue=&filter.a=ok".parseFormData[FormMap]()
    )
    assertEquals(
      ex.errors.toSet,
      Set(
        ParseError("counts.Red", "expected Int, got \"x\"", Some("x")),
        ParseError("counts.Blue", "expected Int, got \"\"", Some(""))
      )
    )
  }

  test("only String keys") {
    assert(compileErrors("summon[FormDataRW[Map[Color, Int]]]").nonEmpty)
  }

  test("a Map can't be read from a value or a list") {
    val ex = intercept[ParsingException]("filter=x".parseFormData[FormMap]())
    assertEquals(ex.errors, Seq(ParseError("filter", "expected Map, got \"x\"", Some("x"))))
    val list = intercept[ParsingException]("filter[0]=x&filter[1]=y".parseFormData[FormMap]())
    assertEquals(list.errors, Seq(ParseError("filter", "expected Map, got a list")))
  }

  test("a Map is written as an object, in the configured style") {
    val value = FormMap(Map("status" -> "open"), Map("Blue" -> 3))
    assertEquals(value.toFormUrlEncoded(WriteOptions.default.withObjDots), "filter.status=open&counts.Blue=3")
    assertEquals(value.toFormUrlEncoded(), "filter%5Bstatus%5D=open&counts%5BBlue%5D=3")
    for config <- Seq(WriteOptions.default, WriteOptions.default.withObjDots) do
      assertEquals(value.toFormUrlEncoded(config).parseFormData[FormMap](), value)
    assertEquals(FormMap(Map.empty, Map.empty).toFormUrlEncoded(), "")
  }

  test("a Map key that can't be read back is not written") {
    for key <- Seq("", "0", "-1", "a.b", "a[b]", "first name") do
      intercept[FormsonException](FormMap(Map(key -> "x"), Map.empty).toFormUrlEncoded())
    // only numbers that read as an index
    assertEquals(
      FormMap(Map("12345678901" -> "x"), Map.empty).toFormUrlEncoded().parseFormData[FormMap](),
      FormMap(Map("12345678901" -> "x"), Map.empty)
    )
  }
}
