# Formson

Typed form-data parsing and writing for Scala 3, cross-built for the JVM, Scala.js and Scala Native.

Formson reads HTML form fields, from a URL-encoded body or a multipart form with files, into case classes and named
tuples, with nested objects, sequences, maps, options, enums, sum types and unions, and writes them back. It is used by
[Sharaf](https://github.com/sake92/sharaf), which it was extracted from.

```scala
//> using scala 3.9.0
//> using dep ba.sake::formson:0.25.0

import ba.sake.formson.*

case class Signup(name: String, age: Int = 18, tags: Seq[String] = Seq.empty) derives FormDataRW

val signup = "name=Amira&tags=web&tags=native".parseFormData[Signup]()
// Signup("Amira", 18, Seq("web", "native"))

signup.copy(age = 30).toFormUrlEncoded(WriteOptions.default.withSeqNoBrackets)
// name=Amira&age=30&tags=web&tags=native
```

With sbt, `"ba.sake" %%% "formson" % "0.25.0"`; with Mill, `mvn"ba.sake::formson::0.25.0"`.

## Parsing

A raw `application/x-www-form-urlencoded` body parses directly, or to a decoded `FormDataMap` first:

```scala
val signup = "name=Amira+H&age=30".parseFormData[Signup]()
// Signup("Amira H", 30)

val values = "name=Amira+H&tags=a&tags=%C4%87".parseFormDataMap()
// SeqMap("name" -> Seq(FormValue.Str("Amira H")), "tags" -> Seq(FormValue.Str("a"), FormValue.Str("ć")))
```

A `FormDataMap` is an ordered map from each field name to its values. A value is a `FormValue`: text
(`FormValue.Str`), an uploaded file (`FormValue.File`) or raw bytes (`FormValue.ByteArray`), as a multipart parser
produces them. Any `Map[String, Seq[FormValue]]` parses the same way:

```scala
import scala.collection.immutable.SeqMap

val form: FormDataMap = SeqMap(
  "name" -> Seq(FormValue.Str("Amira")),
  "age" -> Seq(FormValue.Str("30"))
)
val signup = form.parseFormData[Signup]()
```

Named tuples need no `derives`, and are written back the same way:

```scala
val login = "user=amira&remember=true".parseFormData[(user: String, remember: Boolean)]()

login.toFormUrlEncoded()
// user=amira&remember=true
```

Pairs are split on `&`, then on the first `=`, and only then decoded: `+` is a space and `%XX` a UTF-8 byte, with
malformed UTF-8 replaced by `�`. Decoding follows the WHATWG URL standard (browsers' `URLSearchParams`), and is tested
against it, except that malformed escapes are rejected instead of kept as text. Malformed escapes (`%`, `%4`, `%ZZ`)
and more than 1000 pairs throw `InvalidFormDataException`; pass `maxParams = n` to either method to accept more.

A missing field uses its constructor default, else `None` for `Option` and an empty collection for `Seq`, `List`,
`Vector`, `Set` and `Map`. An empty value (`age=`, `tags[]=`), as an empty form input sends, is read the same way when
there is a default: `"age=".parseFormData[(age: Option[Int])]()` is `(age = None)`. Without a default it is read as it
is: an empty `String`, or an error for `Int`.

A single value, like `age: Int` or `nick: Option[String]`, must not be repeated: `age=1&age=2` is the error
`age: expected one value, got 2 values`. Keys that no field reads are ignored, or kept with [`@other`](#other-fields).

### Checkboxes

An unchecked checkbox sends nothing, so read it as a `Boolean` with a default, and give it `value="true"`, since the
browser sends `on` otherwise:

```scala
case class Settings(newsletter: Boolean = false) derives FormDataRW
// <input type="checkbox" name="newsletter" value="true">

"newsletter=true".parseFormData[Settings]() // Settings(true)
"".parseFormData[Settings]()                // Settings(false)
```

The trick of a hidden `false` input before the checkbox sends two values when it is checked, which is an error for a
single value: use the default instead. Checkboxes sharing a name, and multi-selects, read into a `Seq` or `Set`.

## Errors

Missing required fields and invalid values throw `ParsingException`, which contains the collected `ParseError`s:

```scala
try "age=two".parseFormData[Signup]()
catch
  case ex: ParsingException =>
    ex.errors.foreach(error => println(error.text))
// name: missing
// age: expected Int, got "two"
```

`ParsingException` reports up to 10 errors, including nested-field and sequence errors; its message joins them with
`; `. Each `ParseError` has the key as it appears in the form (`path`, like `address.street` or `tags[1]`), what was
expected and found (`msg`, like `expected Int, got "two"`), and the value found (`value`: the text, the file or the
bytes). Values in messages are quoted, and cut to 100 characters; files and bytes are named (`got a file`). Enums list
their cases, and suggest a close one: `color: expected one of "Red", "Blue", got "red" (did you mean "Red"?)`.

Invalid keys, keys nested more than 32 levels deep, and keys that mix objects and sequences (`p=1&p.number=2`) throw
`FormsonException`.

`parseFormDataEither` returns the errors of a `ParsingException` instead of throwing it. Exceptions are slow on
Scala.js and Scala Native, so it is the faster way to reject invalid forms there. A body or key that can't be read at
all still throws, as above:

```scala
"age=two".parseFormDataEither[Signup]()
// Left(Seq(ParseError("name", "missing"), ParseError("age", "expected Int, got \"two\"", Some("two"))))
```

Sharaf's `FormState` turns these errors into messages next to each input, to show a form again after a failed submit.

## Files

`FormFile` reads and writes an uploaded file: a `java.nio.file.Path` on the JVM and Scala Native, an
`org.scalajs.dom.File` on Scala.js. `Array[Byte]` reads and writes raw bytes, and `FormValue` any one value as it is:

```scala
case class Upload(title: String, file: FormFile, thumbnail: Option[FormFile], attachments: Seq[FormFile])
    derives FormDataRW

val form: FormDataMap = SeqMap(
  "title" -> Seq(FormValue.Str("Report")),
  "file" -> Seq(FormValue.File(java.nio.file.Paths.get("/tmp/upload-1")))
)
form.parseFormData[Upload]()
// Upload("Report", /tmp/upload-1, None, Seq())
```

An empty file input, sent as an empty text value, is a missing `Option[FormFile]`. A value of the wrong kind is an
error that names it: `file: expected file, got "report.pdf"`, `title: expected String, got a file`.

Files and bytes can only be sent as `multipart/form-data`: `toFormDataMap` writes them, and `toFormUrlEncoded` throws
`FormsonException` for them.

## Writing

`toFormUrlEncoded` writes an `application/x-www-form-urlencoded` body, and `toFormDataMap` the raw, unencoded keys and
values, files included. Keys follow field declaration order:

```scala
Signup("Amira H", 30).toFormUrlEncoded()
// name=Amira+H&age=30

Signup("Amira H", 30).toFormDataMap()
// SeqMap("name" -> Seq(FormValue.Str("Amira H")), "age" -> Seq(FormValue.Str("30")))
```

Keys and values are encoded like the WHATWG URL standard (browsers' `URLSearchParams`): as UTF-8, with ASCII letters,
digits and `*-._` kept, a space written as `+`, and everything else as `%XX`. The output is the same on every
platform; a lone surrogate, which has no UTF-8 form, is written as `�`. `parseFormData` reads it back unchanged.

`WriteOptions` choose how sequences and nested objects are written. The default is `WriteOptions.default`: brackets
for both, as HTML forms usually name their inputs. Change it with `withSeqBrackets`, `withSeqNoBrackets`,
`withSeqEmptyBrackets`, `withObjBrackets` and `withObjDots`, or `withSeqWriteMode` and `withObjWriteMode`:

```scala
val options = WriteOptions.default.withSeqNoBrackets.withObjDots
value.toFormUrlEncoded(options)
```

`WriteOptions` replaced the `Config` case class in 0.26.0.

| Mode | Example |
| --- | --- |
| `SeqWriteMode.Brackets` | `tags[0]=scala&tags[1]=web` |
| `SeqWriteMode.NoBrackets` | `tags=scala&tags=web` |
| `SeqWriteMode.EmptyBrackets` | `tags[]=scala&tags[]=web` |
| `ObjWriteMode.Brackets` | `address[street]=Main&address[city]=Sarajevo` |
| `ObjWriteMode.Dots` | `address.street=Main&address.city=Sarajevo` |

All of these styles are read, whatever the `WriteOptions`.

## Supported types

Formson reads and writes:

- `String`, `Boolean`, `Int`, `Long`, `Short`, `Byte`, `Double`, `Float`
- `BigInt`, `BigDecimal` (at most 1000 characters)
- `UUID`, `URI`, and `URL` on the JVM and Scala Native
- `Instant`, `OffsetDateTime`, `ZonedDateTime`, `LocalDateTime`, `LocalDate`, `LocalTime`, `OffsetTime`
- `ZoneId`, `ZoneOffset`
- `Year`, `YearMonth`, `MonthDay`, `Month`, `DayOfWeek` (`Month` and `DayOfWeek` by name, like `JANUARY` and `MONDAY`)
- `Duration`, `Period`
- `FormFile`, `Array[Byte]` and `FormValue` ([files](#files))
- `Option[T]`, `Seq[T]`, `List[T]`, `Vector[T]`, `Set[T]`, `Map[String, V]`
- enums of singleton cases, by case name (`color=Red`), and singleton literal types
- case classes and named tuples, [sum types](#sum-types) (enums and sealed traits with fields), and
  [unions](#union-types)

On Scala.js and Scala Native, `ZoneId` and `ZonedDateTime` read region IDs like `Europe/Paris` only with the time zone
database, which Formson doesn't pull in because of its size. Add `io.github.cquiroz::scala-java-time-tzdb` to your app.

## Custom types

Add a type by mapping an existing instance. `bimap(read)(write)` reports an exception thrown by `read` as a
`ParseError` at the value's key; `emap` lets `read` return `Left(message)` instead:

```scala
case class Email(value: String)

given FormDataRW[Email] =
  FormDataRW[String].emap { text =>
    Either.cond(text.contains("@"), Email(text), "must contain @")
  }(_.value)
// email: must contain @, got "amira"

given FormDataRW[java.util.Currency] =
  FormDataRW[String].bimap(java.util.Currency.getInstance)(_.getCurrencyCode)
```

A mapped instance has no default value; add one with `.withDefault(value)`.

Type errors name the type an instance was mapped from ("expected Int"). Name your own type, and show an example of the
expected form, with `withName` and `withExample`:

```scala
case class UserId(value: Int)

given FormDataRW[UserId] =
  FormDataRW[Int].bimap(UserId(_))(_.value).withName("UserId").withExample("42")
// id: expected UserId like '42', got "abc"
```

Dates, times, durations, periods, UUIDs and URLs show an example of their format by default.

## Sequences

Repeated keys and bracketed keys are supported:

```scala
case class Filters(tags: Seq[String]) derives FormDataRW

"tags=scala&tags=web".parseFormData[Filters]()
"tags[]=scala&tags[]=web".parseFormData[Filters]()
"tags[0]=scala&tags[1]=web".parseFormData[Filters]()
```

### Delimited sequences

`@delimited` reads and writes a `Seq`, `List`, `Vector` or `Set` field as one value, its items joined with a separator:

```scala
case class Post(@delimited(",") tags: Seq[String], title: String = "") derives FormDataRW

"tags=scala,web&title=hello, world".parseFormData[Post]()
// Post(Seq("scala", "web"), "hello, world")

Post(Seq("scala", "web")).toFormUrlEncoded()
// tags=scala%2Cweb&title=
```

Only annotated fields are split. Repeated keys are read too (`tags=a,b&tags=c`), and empty items are skipped
(`tags=a,,b,`). Errors are reported at the item's index after splitting, like `tags[2]`. Writing an item that is empty
or contains the separator throws `FormsonException`, since it couldn't be read back.

## Nested objects

Nested fields support both bracket and dot notation.

```scala
case class Address(street: String, city: String) derives FormDataRW
case class Customer(name: String, address: Address) derives FormDataRW

"name=Amira&address[street]=Main&address[city]=Sarajevo".parseFormData[Customer]()
"name=Amira&address.street=Main&address.city=Sarajevo".parseFormData[Customer]()
```

They are written with brackets by default:

```scala
Customer("Amira", Address("Main", "Sarajevo")).toFormDataMap().keys
// name, address[street], address[city]
```

A sequence of objects, like rows of a table in a form, is written as `items[0][name]`, `items[1][name]`, and so on.

## Maps

A `Map[String, V]` reads an object with any keys, with bracket or dot notation, and is written like a nested object:

```scala
case class Prefs(labels: Map[String, String], quantities: Map[String, Int]) derives FormDataRW

"labels[home]=Home&labels.work=Work&quantities[apples]=2".parseFormData[Prefs]()
// Prefs(Map("home" -> "Home", "work" -> "Work"), Map("apples" -> 2))
```

Keys keep the order of the form. Values can be of any type, including objects and sequences; their errors are reported
at the key, like `quantities.apples: expected Int, got "x"`. A missing or empty `Map` is empty.

A key must read back as the same name, so writing a key that is empty, a number (it would read as a sequence index), or
contains `.`, `[`, `]` or whitespace throws `FormsonException`.

## Flattening

`@flatten` reads and writes the fields of a nested case class as if they were declared in the enclosing one, without a
prefix. Use it to share fields, like an address, between many forms:

```scala
case class Address(street: String, city: String = "Sarajevo") derives FormDataRW
case class Signup(name: String, @flatten address: Address) derives FormDataRW

"name=Amira&street=Main".parseFormData[Signup]()
// Signup("Amira", Address("Main", "Sarajevo"))

Signup("Amira", Address("Main", "Sarajevo")).toFormUrlEncoded()
// name=Amira&street=Main&city=Sarajevo
```

Errors are reported at the keys as they are in the form (`street`, not `address.street`). A default on the `@flatten`
field itself is used only when none of its fields are present. `@flatten` nests, and works inside nested objects too.

The flattened type must be a case class that derives `FormDataRW`. Two fields reading the same key, and a class
flattened into itself, are compile errors. Named tuple fields can't be annotated, so `@flatten` is for case classes.

## Aliases

`@aliases` lists other names a field is read from, like the ones it had before a rename, so old forms and clients keep
working. Only the Scala name is written:

```scala
case class Signup(@aliases("mail") email: String, @aliases("nick") name: String = "") derives FormDataRW

"mail=a@b.c&nick=amira".parseFormData[Signup]()
// Signup("a@b.c", "amira")

Signup("a@b.c", "amira").toFormUrlEncoded()
// email=a%40b.c&name=amira
```

It works the same on the cases of enums and sum types:

```scala
enum Plan derives FormDataRW:
  @aliases("free", "trial") case Basic
  case Pro

"plan=free".parseFormData[(plan: Plan)]()
// (plan = Basic)
```

A form with more than one name of the same field is an error (`nick: same field as "name", expected only one of
them`). Aliases must be string literals, and a name read by two fields or two cases is a compile error. `@flatten` and
`@other` fields have no key of their own, so they can't have aliases; the fields of a flattened class can.

## Fallback cases

An unknown case name is an error, unless one case is marked `@fallback`. Use it where a mistyped or outdated value
shouldn't fail the whole form:

```scala
enum Sort derives FormDataRW:
  @fallback case Newest
  case Price

"sort=bogus".parseFormData[(sort: Sort)]()
// (sort = Newest)
```

It works for sum types too: an unknown `@type` reads as the fallback case, whose fields are read as usual. The unknown
name is not kept. A missing field is not unknown: it still uses its default, or is reported as `missing`. A file is
never a case name, so it is still an error. Only one case can be the fallback.

## Other fields

An `@other` field of type `Map[String, Seq[FormValue]]` collects the fields that no other field reads, and writes them
back. Use it to keep fields you don't model, like extra inputs added by a script, or to be strict about them:

```scala
case class Comment(text: String, @other rest: Map[String, Seq[FormValue]]) derives FormDataRW

val comment = "text=Hi&utm_source=mail".parseFormData[Comment]()
// Comment("Hi", Map("utm_source" -> Seq(FormValue.Str("mail"))))

comment.copy(text = "Hello").toFormUrlEncoded()
// text=Hello&utm_source=mail
```

Keys are relative to the object the field is in. Nested ones are keyed with dots, and objects in sequences with their
index (`f.a`, `s[0].x`), and are written back in the configured style. Unknown files are kept too. To be strict about
unknown fields, check that `rest` holds only the keys you expect.

Only one `@other` field is allowed per class, and not in a `@flatten` class. Writing a key that a field reads, or that
can't be read back (like `a b`), throws `FormsonException`.

## Sum types

An enum or sealed trait whose cases have fields is read and written as an object, with the case name under the `@type`
key, like in Tupson. Cases without fields are written as only that key:

```scala
enum Payment derives FormDataRW:
  case Card(number: String, cvc: Int)
  case Transfer(iban: String)
  case Cash

case class Order(item: String, payment: Payment) derives FormDataRW

"item=book&payment[@type]=Transfer&payment[iban]=BA39".parseFormData[Order]()
// Order("book", Payment.Transfer("BA39"))

Order("book", Payment.Cash).toFormDataMap().keys
// item, payment[@type]
```

A `<select name="payment[@type]">` picks the case, and each case's inputs are read only when it is picked. Rename the
key with `@discriminator`:

```scala
@discriminator("kind")
sealed trait Shape derives FormDataRW
case class Circle(r: Int) extends Shape
case class Rect(w: Int, h: Int) extends Shape
```

An unknown case lists the cases and suggests a close one:
`payment.@type: expected one of "Card", "Transfer", "Cash", got "card" (did you mean "Card"?)`. A case field with the
same name as the key, also through `@flatten`, is a compile error, and so is a sealed type nested in another one. An
enum of singleton cases only, like `enum Color { case Red, Blue }`, is still written as the case name: `color=Red`.

## Union types

Unions of scalars, case classes and named tuples are supported. Use a [sum type](#sum-types) when the form says which
case it is, and a union when the case is told apart by which fields are present:

```scala
val id = "id=123".parseFormData[(id: Int | String)]()
// (id = 123)

case class ByEmail(email: String) derives FormDataRW
case class ByPhone(phone: String) derives FormDataRW

val contact = "phone=123".parseFormData[ByEmail | ByPhone]()
// ByPhone("123")
```

Union candidates are tried in declaration order. A case class or named tuple candidate is skipped when none of its
fields are present but a later candidate's are; ambiguous inputs use the first candidate that parses. When none does,
the error names them all: `id: expected Int or Boolean like 'true', got "x"`. A missing or empty union field uses the
default of its first candidate that has one, like `None` for `String | Option[Int]`.

Named tuples are plain tuples at runtime, so ones with the same number of fields can't be told apart when written. A
union of them, like `(email: String) | (phone: String)`, is a compile error: use case classes or a sum type.

## Benchmarks

JMH-style benchmarks run on the JVM, Scala.js and Scala Native. See [benchmarks/README.md](benchmarks/README.md).
