package ba.sake.formson

import java.net.URI
import java.time.*
import java.util.UUID

enum Color derives FormDataRW:
  case Red
  case Blue

case class FormSimple(
    str: String,
    strOpt: Option[String],
    int: Int,
    uuid: UUID,
    url: URI,
    instant: Instant,
    ldt: LocalDateTime,
    duration: Duration,
    period: Period
) derives FormDataRW
case class FormSimpleReservedChars(`what%the&stu$f?@[]`: String) derives FormDataRW

case class FormEnum(color: Color) derives FormDataRW

case class FormSeq(a: Seq[String]) derives FormDataRW
case class FormSeqSeq(a: Seq[Seq[String]]) derives FormDataRW

case class FormNested(search: String, p: Page) derives FormDataRW
case class Page(number: Int, size: Int) derives FormDataRW

// Option and Seq have global defaults (in typeclass instance)
case class FormDefaults(q: String = "default", opt: Option[String], seq: Seq[String]) derives FormDataRW
case class FormNestedDefaults(search: String = "default", p: Page = Page(0, 10)) derives FormDataRW

package other_package {
  case class PageReq(
      num: Int = 42
  )
}

// defaults are read from generated `<init>$default$N` methods, so these work without -Yretain-trees
case class FormGenericDefaults[A](a: A, label: String = "generic", items: Seq[A] = Seq.empty[A])
object FormGenericDefaults {
  given FormDataRW[FormGenericDefaults[Int]] = FormDataRW.derived
}
case class FormCompanionDefaults(size: Int = FormCompanionDefaults.DefaultSize) derives FormDataRW
object FormCompanionDefaults {
  val DefaultSize = 25
}

case class FormMap(filter: Map[String, String], counts: Map[String, Int]) derives FormDataRW

case class Paging(page: Int = 1, size: Int = 20) derives FormDataRW
case class Sorting(sort: String, @flatten paging: Paging) derives FormDataRW
case class FlatSearch(q: String, @flatten paging: Paging) derives FormDataRW
case class FlatNested(@flatten sorting: Sorting, tags: Seq[String]) derives FormDataRW
case class FlatDefault(q: String, @flatten paging: Paging = Paging(7, 70)) derives FormDataRW
case class Range(min: Int, max: Int) derives FormDataRW
case class FlatRequired(q: String, @flatten range: Range) derives FormDataRW
case class FlatInObject(search: FlatSearch) derives FormDataRW
case class Order(sort: String = "id", desc: Boolean = false) derives FormDataRW
case class FlatTwo(q: String, @flatten paging: Paging, @flatten order: Order) derives FormDataRW
case class Tagged(
    @delimited(",") tags: Seq[String],
    @delimited(separator = "|") ids: Set[Int] = Set.empty,
    @delimited(", ") names: List[String] = Nil,
    q: String = ""
) derives FormDataRW
case class TaggedInObject(filter: Tagged) derives FormDataRW
case class Listing(q: String = "", @flatten paging: Paging, @other rest: Map[String, Seq[FormValue]]) derives FormDataRW
case class ListingInObject(listing: Listing) derives FormDataRW

enum Filter derives FormDataRW:
  case Range(min: Int, max: Int = 100)
  case Exact(value: String)
  case All

@discriminator("kind")
sealed trait Shape derives FormDataRW
case class Circle(r: Int) extends Shape
case class Rect(w: Int, h: Int, @other rest: Map[String, Seq[FormValue]]) extends Shape
case object Dot extends Shape

case class FilterQuery(q: String = "", filter: Option[Filter], filters: Seq[Filter], shape: Shape = Dot)
    derives FormDataRW

case class FormFiles(
    name: String,
    file: FormFile,
    bytes: Array[Byte],
    avatar: Option[FormFile],
    attachments: Seq[FormFile]
) derives FormDataRW

case class FormNestedSeq(search: String, pages: Seq[Page]) derives FormDataRW

case class Upload(title: String, @other rest: Map[String, Seq[FormValue]]) derives FormDataRW

case class ByFirstname(firstname: String) derives FormDataRW
case class ByLastname(lastname: String) derives FormDataRW
case class OptionalLeft(left: Option[String]) derives FormDataRW
