package ba.sake.formson

class FlattenSuite extends munit.FunSuite {

  test("a @flatten field reads and writes its fields without a prefix") {
    val value = FlatSearch("scala", Paging(2, 50))
    assertEquals("q=scala&page=2&size=50".parseFormData[FlatSearch](), value)
    assertEquals(value.toFormUrlEncoded(), "q=scala&page=2&size=50")
  }

  test("several @flatten fields on the same level") {
    val value = FlatTwo("x", Paging(2, 20), Order("name", true))
    assertEquals("q=x&page=2&sort=name&desc=true".parseFormData[FlatTwo](), value)
    assertEquals(value.toFormUrlEncoded(), "q=x&page=2&size=20&sort=name&desc=true")
    assertEquals("q=x".parseFormData[FlatTwo](), FlatTwo("x", Paging(), Order()))
    val ex = intercept[ParsingException]("q=x&page=a&desc=b".parseFormData[FlatTwo]())
    assertEquals(
      ex.errors,
      Seq(
        ParseError("page", "expected Int, got \"a\"", Some("a")),
        ParseError("desc", "expected Boolean like 'true', got \"b\"", Some("b"))
      )
    )
  }

  test("@flatten nests, also inside an object") {
    val nested = FlatNested(Sorting("name", Paging(3, 10)), Seq("a"))
    assertEquals("sort=name&page=3&size=10&tags=a".parseFormData[FlatNested](), nested)
    assertEquals(nested.toFormUrlEncoded(), "sort=name&page=3&size=10&tags%5B0%5D=a")

    val inObject = FlatInObject(FlatSearch("scala", Paging(2, 20)))
    assertEquals("search.q=scala&search.page=2".parseFormData[FlatInObject](), inObject)
    assertEquals(
      inObject.toFormUrlEncoded(WriteOptions.default.withObjDots),
      "search.q=scala&search.page=2&search.size=20"
    )
    for config <- Seq(WriteOptions.default, WriteOptions.default.withObjDots.withSeqNoBrackets) do {
      assertEquals(nested.toFormUrlEncoded(config).parseFormData[FlatNested](), nested)
      assertEquals(inObject.toFormUrlEncoded(config).parseFormData[FlatInObject](), inObject)
    }
  }

  test("the flattened class's defaults are used for its missing fields") {
    assertEquals("q=x".parseFormData[FlatSearch](), FlatSearch("x", Paging(1, 20)))
    assertEquals("q=x&size=".parseFormData[FlatSearch](), FlatSearch("x", Paging(1, 20)))
  }

  test("a default of the @flatten field is used only when none of its fields are present") {
    assertEquals("q=x".parseFormData[FlatDefault](), FlatDefault("x", Paging(7, 70)))
    assertEquals("q=x&size=5".parseFormData[FlatDefault](), FlatDefault("x", Paging(1, 5)))
  }

  test("errors are reported at the keys as they are in the form") {
    val ex = intercept[ParsingException]("min=x".parseFormData[FlatRequired]())
    assertEquals(
      ex.errors,
      Seq(
        ParseError("q", "missing"),
        ParseError("min", "expected Int, got \"x\"", Some("x")),
        ParseError("max", "missing")
      )
    )
    val nested = intercept[ParsingException]("search.q=x&search.page=y".parseFormData[FlatInObject]())
    assertEquals(nested.errors, Seq(ParseError("search.page", "expected Int, got \"y\"", Some("y"))))
  }

  test("a class with only flattened fields matches, as a union member, on their keys") {
    case class OnlyRange(@flatten range: Range) derives FormDataRW
    val rw = summon[FormDataRW[OnlyRange]]
    assert(rw.matches(FormNode.root(form(Map("min" -> Seq("1"))))))
    assert(!rw.matches(FormNode.root(form(Map("range" -> Seq("1"))))))
  }

  test("@flatten is checked at compile time") {
    val clash = compileErrors("""
      case class Clash(page: Int, @flatten paging: Paging) derives FormDataRW
    """)
    assert(clash.contains("Key 'page' is read by more than one field: Clash.page, Clash.paging.page"), clash)

    val siblings = compileErrors("""
      case class Other(size: Int) derives FormDataRW
      case class Siblings(@flatten paging: Paging, @flatten other: Other) derives FormDataRW
    """)
    assert(
      siblings.contains("Key 'size' is read by more than one field: Siblings.paging.size, Siblings.other.size"),
      siblings
    )

    val deep = compileErrors("""
      case class Deep(@flatten sorting: Sorting, @flatten paging: Paging) derives FormDataRW
    """)
    assert(deep.contains("Key 'page' is read by more than one field: Deep.sorting.paging.page, Deep.paging.page"), deep)
    assert(deep.contains("Key 'size' is read by more than one field: Deep.sorting.paging.size, Deep.paging.size"), deep)

    val notCaseClass = compileErrors("""
      case class NotCaseClass(@flatten q: String) derives FormDataRW
    """)
    assert(notCaseClass.contains("@flatten requires a case class: NotCaseClass.q"), notCaseClass)

    val recursive = compileErrors("""
      case class Rec(a: Int, @flatten rec: Option[Rec]) derives FormDataRW
      case class Loop(a: Int, @flatten loop: Loop) derives FormDataRW
    """)
    assert(recursive.contains("@flatten requires a case class: Rec.rec"), recursive)
    assert(recursive.contains("Recursive @flatten at Loop.loop"), recursive)
  }
}
