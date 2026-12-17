package ba.sake.formson

class SumTypeSuite extends munit.FunSuite {

  test("a case is picked by the @type key") {
    assertEquals("@type=Range&min=1&max=5".parseFormData[Filter](), Filter.Range(1, 5))
    assertEquals("@type=Range&min=1".parseFormData[Filter](), Filter.Range(1, 100))
    assertEquals("@type=Exact&value=x".parseFormData[Filter](), Filter.Exact("x"))
    assertEquals("@type=All".parseFormData[Filter](), Filter.All)
    assertEquals(
      "filter.@type=Exact&filter.value=x&filters[0].@type=All&filters[1][@type]=Range&filters[1][min]=2"
        .parseFormData[FilterQuery](),
      FilterQuery(filter = Some(Filter.Exact("x")), filters = Seq(Filter.All, Filter.Range(2, 100)))
    )
    assertEquals("".parseFormData[FilterQuery](), FilterQuery(filter = None, filters = Seq.empty))
  }

  test("@discriminator renames the key") {
    assertEquals("shape.kind=Rect&shape.w=1&shape.h=2".parseFormData[FilterQuery]().shape, Rect(1, 2, Map.empty))
    assertEquals("shape.kind=Dot".parseFormData[FilterQuery]().shape, Dot)
  }

  test("the discriminator is not collected by an @other field of the case") {
    assertEquals("kind=Rect&w=1&h=2&x=3".parseFormData[Shape](), Rect(1, 2, form(Map("x" -> Seq("3")))))
  }

  test("a sum type is written with its case name first") {
    assertEquals((Filter.Range(1, 5): Filter).toFormUrlEncoded(), "%40type=Range&min=1&max=5")
    assertEquals((Filter.All: Filter).toFormUrlEncoded(), "%40type=All")
    val query = FilterQuery("x", Some(Filter.Exact("y")), Seq(Filter.All, Filter.Range(2, 3)), Circle(4))
    assertEquals(
      query.toFormUrlEncoded(WriteOptions.default.withObjDots),
      "q=x&filter%5B0%5D.%40type=Exact&filter%5B0%5D.value=y&filters%5B0%5D.%40type=All&" +
        "filters%5B1%5D.%40type=Range&filters%5B1%5D.min=2&filters%5B1%5D.max=3&shape.kind=Circle&shape.r=4"
    )
    for config <- Seq(WriteOptions.default, WriteOptions.default.withObjDots) do
      assertEquals(query.toFormUrlEncoded(config).parseFormData[FilterQuery](), query)
  }

  test("errors are reported at the keys") {
    def errors(query: String) = intercept[ParsingException](query.parseFormData[FilterQuery]()).errors
    assertEquals(errors("filter.min=1"), Seq(ParseError("filter.@type", "missing")))
    assertEquals(
      errors("filter.@type=range"),
      Seq(
        ParseError(
          "filter.@type",
          "expected one of \"Range\", \"Exact\", \"All\", got \"range\" (did you mean \"Range\"?)",
          Some("range")
        )
      )
    )
    assertEquals(
      errors("filter.@type=Range&filter.min=x&shape.kind=Rect&shape.w=1"),
      Seq(
        ParseError("filter.min", "expected Int, got \"x\"", Some("x")),
        ParseError("shape.h", "missing")
      )
    )
    assertEquals(errors("shape=Dot"), Seq(ParseError("shape", "expected Shape, got \"Dot\"", Some("Dot"))))
  }

  test("an enum of singletons only is still written as its case name") {
    assertEquals(FormEnum(Color.Red).toFormUrlEncoded(), "color=Red")
  }

  test("sum types are checked at compile time") {
    val clash = compileErrors("""
      enum Clash derives FormDataRW:
        case A(`@type`: String)
        case B
    """)
    assert(clash.contains("Discriminator '@type' of Clash clashes with the field Clash.A.@type"), clash)

    val flattenClash = compileErrors("""
      case class Kinded(kind: String) derives FormDataRW
      @discriminator("kind")
      enum FlattenClash derives FormDataRW:
        case A(@flatten k: Kinded)
        case B
    """)
    assert(
      flattenClash.contains("Discriminator 'kind' of FlattenClash clashes with the field FlattenClash.A.k.kind"),
      flattenClash
    )

    val nested = compileErrors("""
      sealed trait Outer derives FormDataRW
      sealed trait Inner extends Outer
      case class A(x: Int) extends Inner
    """)
    assert(nested.contains("Cannot derive FormDataRW for a nested sealed type"), nested)

    val invalid = compileErrors("""
      @discriminator("a.b")
      enum Invalid derives FormDataRW:
        case A(x: Int)
    """)
    assert(invalid.contains("@discriminator key \"a.b\" of Invalid must be a name"), invalid)
  }
}
