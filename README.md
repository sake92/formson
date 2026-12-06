# Formson

Typed form-data parsing and writing for Scala 3.

Formson maps raw HTML form fields to case classes, named tuples, enums, and other Scala values, and can write those
values back to form fields. It is cross-built for the JVM, Scala.js, and Scala Native. Formson is used by
[Sharaf](https://github.com/sake92/sharaf), but has no dependency on Sharaf and can be used on its own.

```scala
//> using scala 3.9.0
//> using dep ba.sake::formson:0.24.0

import ba.sake.formson.*
import scala.collection.immutable.SeqMap

case class SearchParams(
    q: String,
    page: Int = 1,
    tags: Seq[String] = Seq.empty
) derives FormDataRW

val params = SeqMap(
  "q" -> Seq(FormValue.Str("scala")),
  "page" -> Seq(FormValue.Str("2")),
  "tags" -> Seq(FormValue.Str("web"), FormValue.Str("native"))
).parseFormDataMap[SearchParams]

// SearchParams("scala", 2, Seq("web", "native"))

val fields = params.toFormDataMap()
// SeqMap("q" -> ..., "page" -> ..., "tags[0]" -> ..., "tags[1]" -> ...)
```

## Installation

For sbt or Deder:

```scala
"ba.sake::formson:0.24.0"
```

For Scala CLI:

```scala
//> using dep ba.sake::formson:0.24.0
```

## Deriving `FormDataRW`

Derive a reader/writer for a case class or enum:

```scala
import ba.sake.formson.*

case class Page(number: Int, size: Int = 20) derives FormDataRW

enum Status derives FormDataRW:
  case Pending
  case Done

case class SearchParams(q: String, status: Option[Status]) derives FormDataRW
```

Constructor defaults are used when fields are missing. `Option` defaults to `None`, and `Seq`, `List`, and `Set` default
to empty collections.

## Parsing

Parse a raw `FormDataMap`, an ordered map from field names to one or more `FormValue`s:

```scala
val raw: FormDataMap = SeqMap(
  "q" -> Seq(FormValue.Str("scala")),
  "page" -> Seq(FormValue.Str("2"))
)

val params = raw.parseFormDataMap[(q: String, page: Int)]
```

The same method works with derived case classes:

```scala
case class SearchParams(q: String, page: Int) derives FormDataRW

val params = raw.parseFormDataMap[SearchParams]
```

Values in `FormDataMap` are raw, not URL-encoded. Formson does not parse or produce URL-encoded strings; use the
appropriate HTTP or multipart/form-data library to handle transport encoding and decoding.

### Parsing errors

Missing required fields and invalid values throw `ParsingException`. Its `errors` contain structured `ParseError`s,
including field paths, and can include multiple errors:

```scala
try
  raw.parseFormDataMap[SearchParams]
catch
  case ex: ParsingException =>
    ex.errors.foreach(error => println(error.text))
```

## Writing

Use `toFormDataMap` to serialize a value to raw form fields:

```scala
val fields = SearchParams("scala", 2).toFormDataMap()
```

The default configuration writes nested objects with brackets and sequences with indexed brackets. Select another
format with `Config`:

```scala
val config = DefaultFormsonConfig
  .withObjDots
  .withSeqNoBrackets

val fields = SearchParams("scala", 2).toFormDataMap(config)
```

### Nested objects

Nested field names can use bracket notation or dot notation. Both forms are accepted when parsing:

```scala
case class Page(number: Int, size: Int) derives FormDataRW
case class SearchParams(q: String, page: Page) derives FormDataRW

val bracketFields = SeqMap(
  "q" -> Seq(FormValue.Str("scala")),
  "page[number]" -> Seq(FormValue.Str("3")),
  "page[size]" -> Seq(FormValue.Str("50"))
)
val fromBrackets = bracketFields.parseFormDataMap[SearchParams]

val dotFields = SeqMap(
  "q" -> Seq(FormValue.Str("scala")),
  "page.number" -> Seq(FormValue.Str("3")),
  "page.size" -> Seq(FormValue.Str("50"))
)
val fromDots = dotFields.parseFormDataMap[SearchParams]
```

Writing uses bracket notation by default. Choose dots with `Config.withObjDots`.

### Sequences

Parsing accepts repeated, empty-bracket, and indexed field names:

```scala
case class Filters(tags: Seq[String]) derives FormDataRW

SeqMap("tags" -> Seq(FormValue.Str("scala"), FormValue.Str("web")))
  .parseFormDataMap[Filters]

SeqMap("tags[]" -> Seq(FormValue.Str("scala"), FormValue.Str("web")))
  .parseFormDataMap[Filters]

SeqMap(
  "tags[0]" -> Seq(FormValue.Str("scala")),
  "tags[1]" -> Seq(FormValue.Str("web"))
).parseFormDataMap[Filters]
```

Choose the sequence format for writing with `Config`:

| Mode | Example field names |
| --- | --- |
| `SeqWriteMode.Brackets` (default) | `tags[0]`, `tags[1]` |
| `SeqWriteMode.NoBrackets` | `tags` (repeated values) |
| `SeqWriteMode.EmptyBrackets` | `tags[]` (repeated values) |

Nested object fields use either `ObjWriteMode.Brackets` (the default) or `ObjWriteMode.Dots`.

## Named tuples and unions

Named tuples can be parsed and written without a wrapper case class:

```scala
val params = SeqMap(
  "q" -> Seq(FormValue.Str("scala")),
  "page" -> Seq(FormValue.Str("2"))
).parseFormDataMap[(q: String, page: Int)]

val fields = params.toFormDataMap()
```

Scalar unions and unions of named tuples are also supported:

```scala
val id = SeqMap("id" -> Seq(FormValue.Str("123")))
  .parseFormDataMap[(id: Int | String)]

val filter = SeqMap("lastname" -> Seq(FormValue.Str("Hrnjica")))
  .parseFormDataMap[(firstname: String) | (lastname: String)]
```

Union alternatives are tried in declaration order; ambiguous values use the first matching alternative.

## Supported types

Built-in readers and writers are provided for:

- `String`, `Boolean`, `Int`, `Long`, `Double`, and `UUID`
- `URI`, `Instant`, `LocalDate`, `LocalDateTime`, `Duration`, and `Period`
- `Option[T]`, `Seq[T]`, `List[T]`, and `Set[T]`
- Scala enums and singleton literal types
- `Array[Byte]`
- `FormFile` (`java.nio.file.Path` on JVM and Scala Native; `org.scalajs.dom.File` on Scala.js)

Add a custom type with `bimap`:

```scala
enum Color:
  case Red
  case Blue

given FormDataRW[Color] =
  FormDataRW[String].bimap(
    color => color.toString,
    text => Color.valueOf(text)
  )
```

## Build and test

This project uses [Deder](https://github.com/sake92/deder):

```sh
deder exec -t compile
deder exec -t test
```
