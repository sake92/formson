package ba.sake.formson

class OtherSuite extends munit.FunSuite {

  test("an @other field collects the params no other field reads") {
    assertEquals(
      "q=x&page=2&utm_source=mail&utm_source=web&ref=".parseFormData[Listing](),
      Listing("x", Paging(2, 20), form(Map("utm_source" -> Seq("mail", "web"), "ref" -> Seq(""))))
    )
    assertEquals("q=x".parseFormData[Listing](), Listing("x", Paging(), Map.empty))
  }

  test("nested unknown params are keyed with dots, and indices for objects in sequences") {
    assertEquals(
      "f[a]=1&f.b[]=2&f.b[]=3&s[0].x=4&s[1]=5".parseFormData[Listing]().rest.texts,
      Map("f.a" -> Seq("1"), "f.b" -> Seq("2", "3"), "s[0].x" -> Seq("4"), "s[1]" -> Seq("5"))
    )
  }

  test("@other keys are written back, in the configured style") {
    val value = Listing(
      "x",
      Paging(2, 20),
      form(Map("utm_source" -> Seq("mail"), "f.a" -> Seq("1"), "s[0].x" -> Seq("4"), "s[1]" -> Seq("5")))
    )
    assertEquals(
      value.toFormDataMap(WriteOptions.default.withObjDots).texts,
      Map("q" -> Seq("x"), "page" -> Seq("2"), "size" -> Seq("20")) ++ value.rest.texts
    )
    assertEquals(value.toFormDataMap().texts("f[a]"), Seq("1"))
    for config <- Seq(WriteOptions.default, WriteOptions.default.withObjDots, WriteOptions.default.withSeqNoBrackets)
    do {
      assertEquals(value.toFormUrlEncoded(config).parseFormData[Listing](), value)
      val inObject = ListingInObject(value)
      assertEquals(inObject.toFormUrlEncoded(config).parseFormData[ListingInObject](), inObject)
    }
  }

  test("in a nested object, @other keys are relative to it") {
    val value = "listing.q=x&listing.utm=1&top=2".parseFormData[ListingInObject]()
    assertEquals(value, ListingInObject(Listing("x", Paging(), form(Map("utm" -> Seq("1"))))))
    assertEquals(
      value.toFormUrlEncoded(WriteOptions.default.withObjDots),
      "listing.q=x&listing.page=1&listing.size=20&listing.utm=1"
    )
  }

  test("an @other key that can't be read back is not written") {
    for key <- Seq("q", "page", "page.x", "0", "a b", "") do
      intercept[FormsonException](Listing("x", Paging(), form(Map(key -> Seq("1")))).toFormUrlEncoded())
  }

  test("@other doesn't make a union member match") {
    val rw = summon[FormDataRW[Listing]]
    assert(!rw.matches(FormNode.root(form(Map("rest" -> Seq("1"))))))
    assert(rw.matches(FormNode.root(form(Map("page" -> Seq("1"))))))
  }

  test("@other is checked at compile time") {
    val wrongType = compileErrors("""
      case class WrongType(@other rest: Map[String, String]) derives FormDataRW
    """)
    assert(wrongType.contains("@other requires Map[String, Seq[FormValue]]: WrongType.rest"), wrongType)

    val two = compileErrors("""
      case class Two(@other a: Map[String, Seq[FormValue]], @other b: Map[String, Seq[FormValue]]) derives FormDataRW
    """)
    assert(two.contains("Only one @other field is allowed: Two.a, Two.b"), two)

    val inFlatten = compileErrors("""
      case class Inner(x: Int, @other rest: Map[String, Seq[FormValue]]) derives FormDataRW
      case class Outer(@flatten inner: Inner) derives FormDataRW
    """)
    assert(inFlatten.contains("@other is not supported in a @flatten class: Outer.inner.rest"), inFlatten)
  }
}
