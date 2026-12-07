package ba.sake.formson

class ParseEitherSuite extends munit.FunSuite {

  test("parseFormDataEither returns the value") {
    assertEquals("number=1&size=2".parseFormDataEither[Page](), Right(Page(1, 2)))
    assertEquals(Map("number" -> Seq("1"), "size" -> Seq("2")).parseFormDataEither[Page](), Right(Page(1, 2)))
  }

  test("parseFormDataEither returns the errors parseFormData throws") {
    for query <- Seq("", "number=x&size=10", "number=1&number=2&size=y", "size.x=1") do {
      val thrown = intercept[ParsingException](query.parseFormData[Page]()).errors
      assertEquals(query.parseFormDataEither[Page](), Left(thrown))
      assertEquals(query.parseFormDataMap().parseFormDataEither[Page](), Left(thrown))
    }
  }

  test("parseFormDataEither still throws when the form body can't be decoded") {
    intercept[InvalidFormDataException]("number=%ZZ".parseFormDataEither[Page]())
  }
}
