package ba.sake.formson

import java.net.URI
import java.util.UUID
import java.time.*

class FormDataWriteSuite extends munit.FunSuite {

  val uuid: UUID = UUID.fromString("ef42f9e9-79b9-45eb-a938-95ac75aedf87")
  val instant: Instant = Instant.parse("2007-12-03T10:15:30.00Z")
  val ldt: LocalDateTime = LocalDateTime.parse("2007-12-03T10:15:30")
  val period: Period = Period.ofDays(1).plusMonths(4)
  val duration: Duration = Duration.ofHours(5).plusSeconds(2)

  val cfgSeqBrackets = WriteOptions.default.withSeqBrackets.withObjBrackets
  val cfgSeqNoBrackets = WriteOptions.default.withSeqNoBrackets.withObjBrackets
  val cfgSeqEmptyBrackets = WriteOptions.default.withSeqEmptyBrackets.withObjBrackets

  val cfgObjBrackets = WriteOptions.default.withSeqNoBrackets.withObjBrackets
  val cfgObjDots = WriteOptions.default.withSeqNoBrackets.withObjDots

  test("toFormUrlEncoded should write simple fields, in field order") {
    val res1 =
      FormSimple(
        "some text",
        Some("optional"),
        42,
        uuid,
        URI.create("http://example.com"),
        instant,
        ldt,
        duration,
        period
      )
        .toFormUrlEncoded()
    assertEquals(
      res1,
      s"str=some+text&strOpt%5B0%5D=optional&int=42&uuid=$uuid&url=http%3A%2F%2Fexample.com&instant=2007-12-03T10%3A15%3A30Z&ldt=2007-12-03T10%3A15%3A30&duration=PT5H2S&period=P4M1D"
    )
  }

  test("toFormUrlEncoded should write encode fields properly") {
    val res1 = FormSimpleReservedChars("wh!#at%t he&stu$f?@[]").toFormUrlEncoded()
    assertEquals(res1, "what%25the%26stu%24f%3F%40%5B%5D=wh%21%23at%25t+he%26stu%24f%3F%40%5B%5D")
  }

  test("toFormUrlEncoded should write enum fields to string") {
    val res1 = FormEnum(Color.Red).toFormUrlEncoded()
    assertEquals(res1, "color=Red")
  }

  test("toFormUrlEncoded should write seq fields to string") {
    val queryData = FormSeq(Seq("x", "y", "z"))
    assertEquals(queryData.toFormUrlEncoded(cfgSeqNoBrackets), "a=x&a=y&a=z")
    assertEquals(queryData.toFormUrlEncoded(cfgSeqEmptyBrackets), "a%5B%5D=x&a%5B%5D=y&a%5B%5D=z")
    assertEquals(queryData.toFormUrlEncoded(cfgSeqBrackets), "a%5B0%5D=x&a%5B1%5D=y&a%5B2%5D=z")
  }

  test("toFormUrlEncoded should write object fields to string") {
    val queryData = FormNested("what?", Page(5, 42))
    assertEquals(queryData.toFormUrlEncoded(cfgObjBrackets), "search=what%3F&p%5Bnumber%5D=5&p%5Bsize%5D=42")
    assertEquals(queryData.toFormUrlEncoded(cfgObjDots), "search=what%3F&p.number=5&p.size=42")
  }

  test("toFormUrlEncoded should write default fields to string") {
    val res1 = FormDefaults(opt = None, seq = Seq.empty).toFormUrlEncoded()
    assertEquals(res1, "q=default")
  }

  test("toFormUrlEncoded should write named tuple to string") {
    val res1 = (q = "searchme", page = 42).toFormUrlEncoded()
    assertEquals(res1, "q=searchme&page=42")
  }

  test("toFormUrlEncoded should write optional named tuple fields") {
    val present: (opt: Option[String]) = (opt = Some("value"))
    val absent: (opt: Option[String]) = (opt = None)
    assertEquals(present.toFormDataMap().texts, Map("opt[0]" -> Seq("value")))
    assertEquals(absent.toFormDataMap().texts, Map.empty)
  }

  test("WriteOptions compare by value") {
    assertEquals(WriteOptions.default.withObjDots.withObjBrackets, WriteOptions.default)
    assertEquals(WriteOptions.default.withSeqNoBrackets.hashCode, WriteOptions.default.withSeqNoBrackets.hashCode)
    assertNotEquals(WriteOptions.default.withObjDots, WriteOptions.default)
    assertEquals(
      WriteOptions.default.withSeqEmptyBrackets.toString,
      "WriteOptions(seqWriteMode = EmptyBrackets, objWriteMode = Brackets)"
    )
  }
}
