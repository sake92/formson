package ba.sake.formson

import java.net.URI
import java.time.*
import java.util.UUID

import scala.collection.immutable.SeqMap
import scala.collection.mutable
import scala.compiletime.{constValue, constValueTuple, erasedValue, error, summonAll, summonFrom, summonInline}
import scala.deriving.Mirror
import scala.quoted.*
import scala.util.Try
import scala.util.control.NonFatal
import NamedTuple.{AnyNamedTuple, DropNames, Names}

/** Maps a `T` to and from form data. Derive it, or map an existing instance with [[bimap]] or [[emap]].
  */
trait FormDataRW[T] {

  /** The value, or the errors: they are returned, not thrown, as exceptions are slow on Scala.js and Scala Native */
  private[formson] def parse(path: String, node: FormNode): T | ParseFailure

  private[formson] def write(key: String, value: T, out: FormDataWriter): Unit

  /** Value used when the key is missing */
  private[formson] def default: Option[T] = None

  /** Whether `node` may hold a `T`, to choose a member of a union: an object needs at least one of its fields */
  private[formson] def matches(node: FormNode): Boolean = true

  /** The type named in errors: "expected <typeName>, got ..." */
  private[formson] def typeName: String

  /** An example value shown in errors, like "expected LocalDate like '2024-01-31'", or null */
  private[formson] def example: String | Null = null

  /** Converts in both directions. An exception thrown by `read`, like a constructor's `require`, is reported as an
    * error at the value's path, with the exception's message; use [[emap]] to choose the message. The result has no
    * default, see [[withDefault]].
    */
  final def bimap[U](read: T => U)(write: U => T): FormDataRW[U] =
    mapped(
      (path, value) =>
        try read(value)
        catch {
          case e: ParsingException => ParseFailure(e.errors)
          case e: FormsonException => throw e
          case NonFatal(e) =>
            FormDataRW.failed(path, Option(e.getMessage).getOrElse(e.getClass.getSimpleName), value)
        },
      write
    )

  /** Converts in both directions; a `Left(message)` from `read` is reported as an error at the value's path, as
    * `message, got "value"`. An exception thrown by `read` is not caught: it is a bug, not invalid input, and its
    * message is not shown to the client; use [[bimap]] to report exceptions as errors. The result has no default, see
    * [[withDefault]].
    */
  final def emap[U](read: T => Either[String, U])(write: U => T): FormDataRW[U] =
    mapped(
      (path, value) =>
        read(value) match {
          case Right(result) => result
          case Left(message) => FormDataRW.failed(path, message, value)
        },
      write
    )

  /** This instance, using `value` when the key is missing */
  final def withDefault(value: T): FormDataRW[T] = {
    val self = this
    new FormDataRW[T] {
      def parse(path: String, node: FormNode): T | ParseFailure = self.parse(path, node)
      def write(key: String, v: T, out: FormDataWriter): Unit = self.write(key, v, out)
      override def default: Option[T] = Some(value)
      override def matches(node: FormNode): Boolean = self.matches(node)
      def typeName: String = self.typeName
      override def example: String | Null = self.example
    }
  }

  /** This instance, naming `name` as the expected type in its errors: "expected UserId" instead of the type it was
    * mapped from, "expected Int".
    */
  final def withName(name: String): FormDataRW[T] = this match
    case described: DescribedRW[T @unchecked] => DescribedRW(described.inner, name, described.exampleText)
    case _                                    => DescribedRW(this, name, null)

  /** This instance, showing `example` in its errors: "expected LocalDate like '2024-01-31'" */
  final def withExample(example: String): FormDataRW[T] = this match
    case described: DescribedRW[T @unchecked] => DescribedRW(described.inner, described.name, example)
    case _                                    => DescribedRW(this, null, example)

  private[formson] final def mapped[U](read: (String, T) => U | ParseFailure, write: U => T): FormDataRW[U] = {
    val self = this
    val writeU = write
    new FormDataRW[U] {
      def parse(path: String, node: FormNode): U | ParseFailure =
        ParseFailure.flatMap(self.parse(path, node))(read(path, _))
      def write(key: String, value: U, out: FormDataWriter): Unit = self.write(key, writeU(value), out)
      override def matches(node: FormNode): Boolean = self.matches(node)
      def typeName: String = self.typeName
      override def example: String | Null = self.example
    }
  }
}

object FormDataRW extends LowPriorityFormDataRWInstances, FormDataRWPlatform {

  def apply[T](using instance: FormDataRW[T]): FormDataRW[T] = instance

  given FormDataRW[String] = FromStringRW[String]("String", null, Some(_))

  given [T <: Singleton](using v: ValueOf[T]): FormDataRW[T] = {
    val expected = v.value.toString
    FormDataRW[String].emap(str => Either.cond(str == expected, v.value, s"expected ${quoted(expected)}"))(
      _.toString
    )
  }

  given FormDataRW[Boolean] = FromStringRW("Boolean", "true", _.toBooleanOption)
  given FormDataRW[Int] = FromStringRW("Int", null, _.toIntOption)
  given FormDataRW[Long] = FromStringRW("Long", null, _.toLongOption)
  given FormDataRW[Double] = FromStringRW("Double", null, _.toDoubleOption)
  given FormDataRW[Float] = FromStringRW("Float", null, _.toFloatOption)
  given FormDataRW[Short] = FromStringRW("Short", null, _.toShortOption)
  given FormDataRW[Byte] = FromStringRW("Byte", null, _.toByteOption)

  /** Parsing a long digit string takes superlinear time, so longer values are rejected as invalid */
  private val MaxBigNumberLength = 1000
  given FormDataRW[BigInt] = FromStringRW("BigInt", null, bigNumber(BigInt(_)))
  given FormDataRW[BigDecimal] = FromStringRW("BigDecimal", null, bigNumber(BigDecimal(_)))
  private def bigNumber[T](parse: String => T)(str: String): Option[T] =
    if str.length > MaxBigNumberLength then None else Try(parse(str)).toOption
  given FormDataRW[UUID] =
    FromStringRW("UUID", "123e4567-e89b-12d3-a456-426614174000", str => Try(UUID.fromString(str)).toOption)
  given FormDataRW[URI] = FromStringRW("URI", null, str => Try(URI(str)).toOption)
  given FormDataRW[Instant] =
    FromStringRW("Instant", "2024-01-31T10:15:30Z", str => Try(Instant.parse(str)).toOption)
  given FormDataRW[LocalDate] = FromStringRW("LocalDate", "2024-01-31", str => Try(LocalDate.parse(str)).toOption)
  given FormDataRW[LocalDateTime] =
    FromStringRW("LocalDateTime", "2024-01-31T10:15:30", str => Try(LocalDateTime.parse(str)).toOption)
  given FormDataRW[Duration] = FromStringRW("Duration", "PT1H30M", str => Try(Duration.parse(str)).toOption)
  given FormDataRW[Period] = FromStringRW("Period", "P1Y2M3D", str => Try(Period.parse(str)).toOption)
  given FormDataRW[LocalTime] = FromStringRW("LocalTime", "10:15:30", str => Try(LocalTime.parse(str)).toOption)
  given FormDataRW[OffsetDateTime] = FromStringRW(
    "OffsetDateTime",
    "2024-01-31T10:15:30+01:00",
    str => Try(OffsetDateTime.parse(str)).toOption
  )
  given FormDataRW[ZoneOffset] = FromStringRW("ZoneOffset", "+01:00", str => Try(ZoneOffset.of(str)).toOption)
  given FormDataRW[OffsetTime] =
    FromStringRW("OffsetTime", "10:15:30+01:00", str => Try(OffsetTime.parse(str)).toOption)
  given FormDataRW[ZonedDateTime] = FromStringRW(
    "ZonedDateTime",
    "2024-01-31T10:15:30+01:00[Europe/Paris]",
    str => Try(ZonedDateTime.parse(str)).toOption
  )
  given FormDataRW[ZoneId] = FromStringRW("ZoneId", "Europe/Paris", str => Try(ZoneId.of(str)).toOption)
  given FormDataRW[MonthDay] = FromStringRW("MonthDay", "--01-31", str => Try(MonthDay.parse(str)).toOption)
  given FormDataRW[YearMonth] = FromStringRW("YearMonth", "2024-01", str => Try(YearMonth.parse(str)).toOption)
  given FormDataRW[Year] = FromStringRW("Year", "2024", str => Try(Year.parse(str)).toOption)
  given FormDataRW[Array[Byte]] = BytesRW

  /** Any one value, as it is: text, a file or bytes */
  given FormDataRW[FormValue] = AnyValueRW

  // the FormFile instance is in FormDataRWPlatform: FormFile is a different type on each platform
  private[formson] val fileRW: FormDataRW[FormFile] = FileRW

  given FormDataRW[DayOfWeek] =
    enumRW("DayOfWeek", DayOfWeek.values.map(_.name), DayOfWeek.values.toList, _.ordinal)
  given FormDataRW[Month] = enumRW("Month", Month.values.map(_.name), Month.values.toList, _.ordinal)

  /* collections */

  /** `None` when there is no value or one empty one (`?opt=`), else reads what `T` reads */
  given [T](using rw: FormDataRW[T]): FormDataRW[Option[T]] with {
    private[formson] def parse(path: String, node: FormNode): Option[T] | ParseFailure = node match
      case _ if FormNode.isEmpty(node) => None
      case s: SeqNode if s.length == 1  => ParseFailure.map(rw.parse(s"$path[0]", s(0)))(Some(_))
      case other                        => ParseFailure.map(rw.parse(path, other))(Some(_))

    private[formson] def write(key: String, value: Option[T], out: FormDataWriter): Unit =
      value.foreach(v => rw.write(out.itemKey(key, 0), v, out))

    override private[formson] def default: Option[Option[T]] = Some(None)
    private[formson] def typeName: String = rw.typeName
    override private[formson] def example: String | Null = rw.example
  }

  given [T](using rw: FormDataRW[T]): FormDataRW[Seq[T]] with {
    private[formson] def parse(path: String, node: FormNode): Seq[T] | ParseFailure =
      parseItems(path, node, "Seq")

    private[formson] def write(key: String, values: Seq[T], out: FormDataWriter): Unit =
      writeItems(key, values, out)

    override private[formson] def default: Option[Seq[T]] = Some(Seq.empty)
    private[formson] def typeName: String = "Seq"
  }

  given [T](using rw: FormDataRW[T]): FormDataRW[List[T]] with {
    private[formson] def parse(path: String, node: FormNode): List[T] | ParseFailure =
      ParseFailure.map(parseItems(path, node, "List"))(_.toList)

    private[formson] def write(key: String, values: List[T], out: FormDataWriter): Unit =
      writeItems(key, values, out)

    override private[formson] def default: Option[List[T]] = Some(Nil)
    private[formson] def typeName: String = "List"
  }

  given [T](using rw: FormDataRW[T]): FormDataRW[Vector[T]] with {
    private[formson] def parse(path: String, node: FormNode): Vector[T] | ParseFailure =
      parseItems(path, node, "Vector")

    private[formson] def write(key: String, values: Vector[T], out: FormDataWriter): Unit =
      writeItems(key, values, out)

    override private[formson] def default: Option[Vector[T]] = Some(Vector.empty)
    private[formson] def typeName: String = "Vector"
  }

  given [T](using rw: FormDataRW[T]): FormDataRW[Set[T]] with {
    private[formson] def parse(path: String, node: FormNode): Set[T] | ParseFailure =
      ParseFailure.map(parseItems(path, node, "Set"))(_.toSet)

    private[formson] def write(key: String, values: Set[T], out: FormDataWriter): Unit =
      writeItems(key, values, out)

    override private[formson] def default: Option[Set[T]] = Some(Set.empty)
    private[formson] def typeName: String = "Set"
  }

  /** An object with any keys, `filter.status=open` or `filter[status]=open` */
  given [V](using vrw: FormDataRW[V]): FormDataRW[Map[String, V]] with {
    private[formson] def parse(path: String, node: FormNode): Map[String, V] | ParseFailure = node match
      case obj: ObjNode =>
        val acc = SeqMap.newBuilder[String, V]
        var errors: ParseErrors | Null = null
        val names = obj.names.iterator
        while names.hasNext && (errors == null || !errors.full) do {
          val name = names.next()
          vrw.parse(if path.isEmpty then name else s"$path.$name", obj.get(name).nn) match
            case failure: ParseFailure => errors = ParseErrors.add(errors, failure)
            case value                 => acc += name -> value.asInstanceOf[V]
        }
        if errors != null then errors.failure else acc.result()
      case other => wrongShape(path, "Map", null, other)

    private[formson] def write(key: String, values: Map[String, V], out: FormDataWriter): Unit =
      values.foreach((k, v) => vrw.write(out.fieldKey(key, mapKey(k)), v, out))

    override private[formson] def default: Option[Map[String, V]] = Some(Map.empty)
    override private[formson] def matches(node: FormNode): Boolean = node.isInstanceOf[ObjNode]
    private[formson] def typeName: String = "Map"

    /** `k`, checked to read back as the same name, not as an index or more segments */
    private def mapKey(k: String): String =
      if !KeyScanner.isFieldName(k) then
        throw FormsonException(
          s"Map key ${quoted(k)} can't be read back: " +
            "it must not be empty, a number, or contain '.', '[', ']' or whitespace"
        )
      k
  }

  private def parseItems[T](path: String, node: FormNode, expected: String)(using
      rw: FormDataRW[T]
  ): Vector[T] | ParseFailure =
    node match
      case s: SeqNode =>
        val acc = Vector.newBuilder[T]
        var errors: ParseErrors | Null = null
        var i = 0
        while i < s.length && (errors == null || !errors.full) do {
          rw.parse(s"$path[$i]", s(i)) match
            case failure: ParseFailure => errors = ParseErrors.add(errors, failure)
            case value                 => acc += value.asInstanceOf[T]
          i += 1
        }
        if errors != null then errors.failure else acc.result()
      case other => wrongShape(path, expected, null, other)

  private def writeItems[T](key: String, values: Iterable[T], out: FormDataWriter)(using
      rw: FormDataRW[T]
  ): Unit = {
    var i = 0
    values.foreach { v =>
      rw.write(out.itemKey(key, i), v, out)
      i += 1
    }
  }

  /* derived instances */

  /** Derives an instance for a case class, or for an enum or sealed trait: with singleton cases only it is written as
    * the case name, else as an object with a discriminator, `@type` unless renamed with `@discriminator`.
    */
  inline def derived[T](using m: Mirror.Of[T]): FormDataRW[T] =
    inline m match
      case p: Mirror.ProductOf[T] =>
        ProductRW[T](
          constValue[p.MirroredLabel],
          labels[p.MirroredElemLabels],
          instances[p.MirroredElemTypes],
          defaultValues[T],
          flattenedFields[T],
          delimiters[T],
          otherField[T],
          fieldAliases[T],
          args => p.fromProduct(Tuple.fromArray(args))
        )
      case s: Mirror.SumOf[T] =>
        inline if allSingletons[s.MirroredElemTypes] then
          CaseNamesRW.of(
            enumRW[T](
              constValue[s.MirroredLabel],
              labels[s.MirroredElemLabels],
              singletons[s.MirroredElemTypes, T],
              s.ordinal
            ),
            caseAliases[T],
            fallbackCase[T]
          )
        else
          SumRW[T](
            constValue[s.MirroredLabel],
            discriminatorKey[T],
            labels[s.MirroredElemLabels],
            caseInstances[s.MirroredElemTypes],
            caseAliases[T],
            fallbackCase[T],
            s.ordinal
          )

  private[formson] def enumRW[T](
      name: String,
      labels: Array[String],
      values: List[T],
      ordinal: T => Int
  ): FormDataRW[T] = {
    val byLabel = labels.zip(values).toMap
    val possible = oneOf(labels)
    FormDataRW[String]
      .mapped(
        (path, label) => {
          byLabel.get(label) match
            case Some(value) => value
            case None =>
              val suggested = Suggestions.didYouMean(label, labels)
              val note = if suggested == null then "" else s" ($suggested)"
              ParseFailure(path, s"$possible, got ${quoted(label)}$note", Some(label))
        },
        value => labels(ordinal(value))
      )
      .withName(name)
  }

  private transparent inline def allSingletons[Elems <: Tuple]: Boolean =
    inline erasedValue[Elems] match
      case _: EmptyTuple => true
      case _: (elem *: rest) =>
        summonFrom {
          case _: ValueOf[`elem`] => allSingletons[rest]
          case _                  => false
        }

  private inline def caseInstances[Elems <: Tuple]: Array[FormDataRW[Any]] =
    inline erasedValue[Elems] match
      case _: EmptyTuple     => Array.empty
      case _: (elem *: rest) => caseInstance[elem] +: caseInstances[rest]

  private inline def caseInstance[E]: FormDataRW[Any] =
    summonFrom {
      case v: ValueOf[E] => SingletonCaseRW(v.value)
      case m: Mirror.ProductOf[E] =>
        ProductRW[E](
          constValue[m.MirroredLabel],
          labels[m.MirroredElemLabels],
          instances[m.MirroredElemTypes],
          defaultValues[E],
          flattenedFields[E],
          delimiters[E],
          otherField[E],
          fieldAliases[E],
          args => m.fromProduct(Tuple.fromArray(args))
        ).asInstanceOf[FormDataRW[Any]]
      case _ => error("Cannot derive FormDataRW for a nested sealed type, only for case classes and singletons")
    }

  /** The discriminator key of a sum type: `@type`, like in Tupson, or the one of its `@discriminator`. Checks at compile time that it
    * is a valid key, and that no case reads it as a field, its flattened fields' included.
    */
  private inline def discriminatorKey[T]: String = ${ discriminatorKeyExpr[T] }

  private def discriminatorKeyExpr[T: Type](using Quotes): Expr[String] = {
    import quotes.reflect.*
    val sum = TypeRepr.of[T].dealias.typeSymbol
    val key = sum.getAnnotation(TypeRepr.of[discriminator].typeSymbol) match
      case None => "@type"
      case Some(annotation) =>
        annotation match
          case Apply(_, List(Literal(StringConstant(key))))              => key
          case Apply(_, List(NamedArg(_, Literal(StringConstant(key))))) => key
          case _ => report.errorAndAbort(s"@discriminator needs a constant key: ${sum.name}")
    if !KeyScanner.isFieldName(key) then
      report.errorAndAbort(s"@discriminator key ${quoted(key)} of ${sum.name} must be a name, without '.', '[', ']'")

    def check(tpe: TypeRepr, location: String): Unit = {
      val cls = tpe.typeSymbol
      cls.primaryConstructor.paramSymss.flatten.filter(_.isTerm).foreach { param =>
        val fieldLocation = s"$location.${param.name}"
        if param.hasAnnotation(TypeRepr.of[flatten].typeSymbol) then {
          val field = cls.caseFields.find(_.name == param.name).getOrElse(param)
          check(tpe.memberType(field).widenTermRefByName.dealias, fieldLocation)
        } else if (param.name :: AliasNames.ofField(param, fieldLocation)).contains(key) &&
          !param.hasAnnotation(TypeRepr.of[other].typeSymbol)
        then
          report.errorAndAbort(s"Discriminator '$key' of ${sum.name} clashes with the field $fieldLocation")
      }
    }
    sum.children.filter(_.isClassDef).foreach(child => check(child.typeRef, s"${sum.name}.${child.name}"))
    Expr(key)
  }

  private inline def singletons[Elems <: Tuple, T]: List[T] =
    inline erasedValue[Elems] match
      case _: EmptyTuple     => Nil
      case _: (elem *: rest) => singleton[elem, T] :: singletons[rest, T]

  private inline def singleton[E, T]: T =
    summonFrom {
      case v: ValueOf[E] => v.value.asInstanceOf[T]
      case _ =>
        error("Cannot derive FormDataRW for a sum type with non-singleton cases, only for an enum of singletons")
    }

  inline given autoderiveUnion[T: IsUnion]: FormDataRW[T] = ${ deriveUnion[T] }

  private def deriveUnion[T: Type](using Quotes): Expr[FormDataRW[T]] = {
    import quotes.reflect.*
    checkNamedTuples[T]
    TypeRepr.of[T].dealias match
      case OrType(left, right) =>
        left.asType match
          case '[l] =>
            right.asType match
              case '[r] =>
                '{
                  UnionRW[T](
                    summonInline[FormDataRW[l]].asInstanceOf[FormDataRW[Any]],
                    summonInline[FormDataRW[r]].asInstanceOf[FormDataRW[Any]],
                    // named tuples erase to plain tuples: checkNamedTuples rejects those this can't tell apart
                    (value: T) => value.isInstanceOf[l @unchecked]
                  )
                }
      case _ => report.errorAndAbort(s"Cannot derive FormDataRW for non-union type ${Type.show[T]}")
  }

  /** Named tuples are plain tuples at runtime, so writing a union can't tell apart those with as many fields, and could
    * use the wrong names. Reading could, by the keys, but an instance does both: rejects such unions.
    */
  private def checkNamedTuples[T: Type](using Quotes): Unit = {
    import quotes.reflect.*

    def members(tpe: TypeRepr): List[TypeRepr] = tpe.dealias match
      case OrType(left, right) => members(left) ++ members(right)
      case other               => List(other)

    /* The types in a tuple type, written as `(A, B)` or `A *: B *: EmptyTuple` */
    def elements(tuple: TypeRepr): List[TypeRepr] = tuple.dealias match
      case AppliedType(cons, List(head, tail)) if cons.typeSymbol == TypeRepr.of[*:].typeSymbol =>
        head :: elements(tail)
      case AppliedType(_, args) => args
      case _                    => Nil

    /* Each named tuple, shown like "(a: Int, b: String)", with its number of fields */
    val tuples = members(TypeRepr.of[T]).collect {
      case tpe @ AppliedType(_, List(names, values)) if tpe <:< TypeRepr.of[AnyNamedTuple] =>
        val fields = elements(names).zip(elements(values)).map { (name, value) =>
          val label = name match
            case ConstantType(StringConstant(label)) => label
            case other                               => other.show
          s"$label: ${value.show(using Printer.TypeReprShortCode)}"
        }
        fields.mkString("(", ", ", ")") -> fields.length
    }
    for {
      ((left, leftSize), i) <- tuples.zipWithIndex
      (right, rightSize) <- tuples.drop(i + 1)
      // above 22 fields they all have the same runtime class
      if leftSize == rightSize || (leftSize > 22 && rightSize > 22)
    } report.errorAndAbort(
      s"Cannot derive FormDataRW for the union of $left and $right: named tuples with the same number of fields " +
        "can't be told apart at runtime. Use case classes, or an enum or sealed trait."
    )
  }

  // Calls the compiler-generated `Companion.<init>$default$N` method for each field with a default.
  // Unlike reading the default expression's tree, this works without -Yretain-trees.
  private inline def defaultValues[T]: Array[Option[() => Any]] = ${ defaultValuesExpr[T] }

  private def defaultValuesExpr[T: Type](using Quotes): Expr[Array[Option[() => Any]]] = {
    import quotes.reflect.*
    val tpe = TypeRepr.of[T].dealias
    val sym = tpe.typeSymbol
    val companion = sym.companionModule
    val terms = sym.primaryConstructor.paramSymss.flatten
      .filter(_.isTerm)
      .zipWithIndex
      .map { case (param, i) =>
        val defaultValue = Option
          .when(param.flags.is(Flags.HasDefault)) {
            companion.declaredMethod(s"$$lessinit$$greater$$default$$${i + 1}").headOption
          }
          .flatten
          .map { defaultMethod =>
            val select = Ref(companion).select(defaultMethod)
            val takesTypeParams = defaultMethod.paramSymss.headOption.exists(_.exists(_.isType))
            val call = if takesTypeParams then select.appliedToTypes(tpe.typeArgs) else select
            call.asExprOf[Any]
          }
        defaultValue match
          case None        => '{ None }
          case Some(value) => '{ Some(() => $value) }
      }
    '{ Array(${ Varargs(terms) }*) }
  }

  /** Which fields are `@flatten`ed. Checks at compile time that each is a case class, not flattened into itself, and
    * that no two fields, flattened ones' included, read the same key.
    */
  private inline def flattenedFields[T]: Array[Boolean] = ${ flattenedFieldsExpr[T] }

  private def flattenedFieldsExpr[T: Type](using Quotes): Expr[Array[Boolean]] = {
    import quotes.reflect.*
    val flattenAnnotation = TypeRepr.of[flatten].typeSymbol
    def params(cls: Symbol): List[Symbol] = cls.primaryConstructor.paramSymss.flatten.filter(_.isTerm)

    /* The keys a case class reads, each with the field it comes from, like `Search.paging.page` */
    def keys(tpe: TypeRepr, location: String, ancestors: Set[Symbol]): List[(String, String)] = {
      val cls = tpe.typeSymbol
      params(cls).flatMap { param =>
        val fieldLocation = s"$location.${param.name}"
        if param.hasAnnotation(TypeRepr.of[other].typeSymbol) then {
          if ancestors.size > 1 then
            report.errorAndAbort(s"@other is not supported in a @flatten class: $fieldLocation")
          Nil
        } else if param.hasAnnotation(flattenAnnotation) then {
          val field = cls.caseFields.find(_.name == param.name).getOrElse(param)
          val fieldTpe = tpe.memberType(field).widenTermRefByName.dealias
          val fieldCls = fieldTpe.typeSymbol
          if !fieldCls.flags.is(Flags.Case) || fieldCls.flags.is(Flags.Module) || fieldCls.isNoSymbol then
            report.errorAndAbort(s"@flatten requires a case class: $fieldLocation")
          if ancestors.contains(fieldCls) then report.errorAndAbort(s"Recursive @flatten at $fieldLocation")
          keys(fieldTpe, fieldLocation, ancestors + fieldCls)
        } else (param.name :: AliasNames.ofField(param, fieldLocation)).map(_ -> fieldLocation)
      }
    }

    val tpe = TypeRepr.of[T].dealias
    val cls = tpe.typeSymbol
    keys(tpe, cls.name, Set(cls)).groupBy(_._1).toList.sortBy(_._1).foreach { (key, fields) =>
      if fields.length > 1 then
        report.error(s"Key '$key' is read by more than one field: ${fields.map(_._2).mkString(", ")}")
    }
    val flags = params(cls).map(param => Expr(param.hasAnnotation(flattenAnnotation)))
    '{ Array(${ Varargs(flags) }*) }
  }

  /** The aliases of each field, or null. Checks at compile time that a `@flatten` or `@other` field has none; that they
    * don't clash with other keys is checked in [[flattenedFields]].
    */
  private inline def fieldAliases[T]: Array[Array[String] | Null] = ${ fieldAliasesExpr[T] }

  private def fieldAliasesExpr[T: Type](using Quotes): Expr[Array[Array[String] | Null]] = {
    import quotes.reflect.*
    val cls = TypeRepr.of[T].dealias.typeSymbol
    val names = cls.primaryConstructor.paramSymss.flatten.filter(_.isTerm).map { param =>
      val location = s"${cls.name}.${param.name}"
      if param.hasAnnotation(TypeRepr.of[fallback].typeSymbol) then
        report.errorAndAbort(s"@fallback goes on a case of an enum or sum type, not on a field: $location")
      AliasNames.ofField(param, location) match
        case Nil => '{ null }
        case found =>
          if param.hasAnnotation(TypeRepr.of[flatten].typeSymbol) then
            report.errorAndAbort(s"Cannot combine @flatten and @aliases on $location")
          if param.hasAnnotation(TypeRepr.of[other].typeSymbol) then
            report.errorAndAbort(s"Cannot combine @other and @aliases on $location")
          '{ Array[String](${ Varargs(found.map(Expr(_))) }*) }
    }
    '{ Array[Array[String] | Null](${ Varargs(names) }*) }
  }

  /** The case name of each alias of an enum's or sum type's cases. Checks at compile time that no two cases share one.
    */
  private inline def caseAliases[T]: Map[String, String] = ${ caseAliasesExpr[T] }

  private def caseAliasesExpr[T: Type](using Quotes): Expr[Map[String, String]] = {
    import quotes.reflect.*
    val sum = TypeRepr.of[T].dealias.typeSymbol
    val cases = sum.children.map { child =>
      val name = child.name.stripSuffix("$")
      name -> AliasNames.of(List(child, child.moduleClass, child.companionModule), name, s"${sum.name}.$name")
    }
    cases.flatMap((name, aliases) => (name :: aliases).map(_ -> name)).groupBy(_._1).toList.sortBy(_._1).foreach {
      (read, names) =>
        if names.length > 1 then
          report.errorAndAbort(
            s"Name '$read' is read by more than one case of ${sum.name}: ${names.map(_._2).mkString(", ")}"
          )
    }
    val pairs = cases.flatMap((name, aliases) => aliases.map(alias => Expr(alias -> name)))
    '{ Map[String, String](${ Varargs(pairs) }*) }
  }

  /** The name of the `@fallback` case of an enum or sum type, or null. Checks at compile time that there is at most one.
    */
  private inline def fallbackCase[T]: String | Null = ${ fallbackCaseExpr[T] }

  private def fallbackCaseExpr[T: Type](using Quotes): Expr[String | Null] = {
    import quotes.reflect.*
    val annotation = TypeRepr.of[fallback].typeSymbol
    val sum = TypeRepr.of[T].dealias.typeSymbol
    val names = sum.children
      .filter(c => List(c, c.moduleClass, c.companionModule).exists(s => !s.isNoSymbol && s.hasAnnotation(annotation)))
      .map(_.name.stripSuffix("$"))
    names match
      case Nil        => '{ null }
      case List(name) => Expr(name)
      case _ => report.errorAndAbort(s"Only one @fallback case is allowed in ${sum.name}: ${names.mkString(", ")}")
  }

  /** The separator of each `@delimited` field, or null. Checks at compile time that it is a non-empty constant, on a
    * `Seq`, `List`, `Vector` or `Set` field that is not `@flatten`ed.
    */
  private inline def delimiters[T]: Array[String | Null] = ${ delimitersExpr[T] }

  private def delimitersExpr[T: Type](using Quotes): Expr[Array[String | Null]] = {
    import quotes.reflect.*
    val tpe = TypeRepr.of[T].dealias
    val cls = tpe.typeSymbol
    val separators = cls.primaryConstructor.paramSymss.flatten.filter(_.isTerm).map { param =>
      val location = s"${cls.name}.${param.name}"
      param.getAnnotation(TypeRepr.of[delimited].typeSymbol) match
        case None => '{ null }
        case Some(annotation) =>
          val separator = annotation match
            case Apply(_, List(Literal(StringConstant(sep))))              => sep
            case Apply(_, List(NamedArg(_, Literal(StringConstant(sep))))) => sep
            case _ => report.errorAndAbort(s"@delimited needs a constant separator: $location")
          if separator.isEmpty then report.errorAndAbort(s"@delimited needs a non-empty separator: $location")
          if param.hasAnnotation(TypeRepr.of[flatten].typeSymbol) then
            report.errorAndAbort(s"Cannot combine @flatten and @delimited on $location")
          val field = cls.caseFields.find(_.name == param.name).getOrElse(param)
          val fieldTpe = tpe.memberType(field).widenTermRefByName.dealias
          val isCollection = Seq(TypeRepr.of[Seq[?]], TypeRepr.of[List[?]], TypeRepr.of[Vector[?]], TypeRepr.of[Set[?]])
            .exists(fieldTpe <:< _)
          if !isCollection then report.errorAndAbort(s"@delimited requires a Seq, List, Vector or Set: $location")
          Expr(separator)
    }
    '{ Array[String | Null](${ Varargs(separators) }*) }
  }

  /** The index of the `@other` field, or -1. Checks at compile time that there is at most one, of type `Map[String,
    * Seq[FormValue]]`, and not also `@flatten` or `@delimited`.
    */
  private inline def otherField[T]: Int = ${ otherFieldExpr[T] }

  private def otherFieldExpr[T: Type](using Quotes): Expr[Int] = {
    import quotes.reflect.*
    val tpe = TypeRepr.of[T].dealias
    val cls = tpe.typeSymbol
    val params = cls.primaryConstructor.paramSymss.flatten.filter(_.isTerm)
    val others = params.zipWithIndex.filter((param, _) => param.hasAnnotation(TypeRepr.of[other].typeSymbol))
    if others.length > 1 then
      report.errorAndAbort(
        s"Only one @other field is allowed: ${others.map(o => s"${cls.name}.${o._1.name}").mkString(", ")}"
      )
    others.headOption match
      case None => Expr(-1)
      case Some((param, index)) =>
        val location = s"${cls.name}.${param.name}"
        if param.hasAnnotation(TypeRepr.of[flatten].typeSymbol) then
          report.errorAndAbort(s"Cannot combine @flatten and @other on $location")
        if param.hasAnnotation(TypeRepr.of[delimited].typeSymbol) then
          report.errorAndAbort(s"Cannot combine @delimited and @other on $location")
        val field = cls.caseFields.find(_.name == param.name).getOrElse(param)
        if !(tpe.memberType(field).widenTermRefByName.dealias =:= TypeRepr.of[Map[String, Seq[FormValue]]]) then
          report.errorAndAbort(s"@other requires Map[String, Seq[FormValue]]: $location")
        Expr(index)
  }

  /** Reports a node that is not what `expected` reads: "expected Page, got "5"", "expected Int, got an object" */
  private[formson] def wrongShape(
      path: String,
      expected: String,
      example: String | Null,
      node: FormNode
  ): ParseFailure = {
    val value: FormValue | Null = node match
      case v: ValueNode                => v.value
      case s: SeqNode if s.length == 1 => s.valueAt(0)
      case _                           => null
    value match
      case null =>
        val actual = node match
          case _: ObjNode => "an object"
          case _          => "a list"
        ParseFailure(path, s"${expectation(expected, example)}, got $actual")
      case value: FormValue => wrongValue(path, expectation(expected, example), value)
  }

  /** Reports `value` at `path`: "problem, got "text"", "problem, got a file" */
  private[formson] def wrongValue(path: String, problem: String, value: FormValue): ParseFailure = value match
    case FormValue.Str(text)       => failed(path, problem, text)
    case FormValue.File(file)      => ParseFailure(path, s"$problem, got ${describe(value)}", Some(file))
    case FormValue.ByteArray(data) => ParseFailure(path, s"$problem, got ${describe(value)}", Some(data))

  /** How `value` is named in errors: its quoted text, "a file" or "bytes" */
  private[formson] def describe(value: FormValue): String = value match
    case FormValue.Str(text)    => quoted(text)
    case FormValue.File(_)      => "a file"
    case FormValue.ByteArray(_) => "bytes"

  /** Reports `value` at `path`: "problem, got "value"" */
  private[formson] def failed(path: String, problem: String, value: Any): ParseFailure =
    ParseFailure(path, s"$problem, got ${quoted(value.toString)}", Some(value))

  /** "expected LocalDate like '2024-01-31'", or "expected Int" without an example */
  private[formson] def expectation(name: String, example: String | Null): String =
    if example == null then s"expected $name" else s"expected $name like '$example'"

  /** "expected one of "Red", "Blue"", naming up to five */
  private def oneOf(names: Array[String]): String = {
    val shown = names.iterator.take(5).map(quoted).mkString(", ")
    if names.length <= 5 then s"expected one of $shown" else s"expected one of $shown, … (${names.length - 5} more)"
  }

  /** `text` in double quotes, with `"` and `\` escaped, cut to 100 characters */
  private[formson] def quoted(text: String): String = {
    val shown = if text.length > 100 then text.take(100) + "…" else text
    "\"" + shown.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
  }
}

private[formson] trait LowPriorityFormDataRWInstances {

  inline given autoderiveNamedTuple[T <: AnyNamedTuple]: FormDataRW[T] = {
    val fieldLabels = labels[Names[T]]
    ProductRW[T](
      "Object",
      fieldLabels,
      instances[DropNames[T]],
      Array.fill(fieldLabels.length)(None),
      Array.fill(fieldLabels.length)(false),
      Array.fill[String | Null](fieldLabels.length)(null),
      -1,
      args => Tuple.fromArray(args).asInstanceOf[T]
    )
  }

  protected inline def labels[Labels <: Tuple]: Array[String] =
    constValueTuple[Labels].toArray.map(_.toString)

  protected inline def instances[Elems <: Tuple]: Array[FormDataRW[Any]] =
    summonAll[Tuple.Map[Elems, FormDataRW]].toArray.map(_.asInstanceOf[FormDataRW[Any]])
}

/** A case class or named tuple, read from an object and written field by field. Errors of all fields are reported. */
private[formson] final class ProductRW[T](
    val typeName: String,
    labels: Array[String],
    instances: Array[FormDataRW[Any]],
    defaults: Array[Option[() => Any]],
    flattened: Array[Boolean],
    delimiters: Array[String | Null],
    other: Int,
    aliases: Array[Array[String] | Null],
    construct: Array[Any] => T
) extends FormDataRW[T] {

  /** Without aliases. Also called by instances derived with Formson 0.26: keep the signature. */
  def this(
      typeName: String,
      labels: Array[String],
      instances: Array[FormDataRW[Any]],
      defaults: Array[Option[() => Any]],
      flattened: Array[Boolean],
      delimiters: Array[String | Null],
      other: Int,
      construct: Array[Any] => T
  ) = this(
    typeName,
    labels,
    instances,
    defaults,
    flattened,
    delimiters,
    other,
    Array.fill[Array[String] | Null](labels.length)(null),
    construct
  )

  /** The names this class reads from its object, its flattened fields' included */
  private[formson] lazy val knownNames: Set[String] =
    labels.indices.iterator.flatMap { i =>
      if flattened(i) then instances(i).asInstanceOf[ProductRW[?]].knownNames
      else if i == other then Nil
      else {
        val others = aliases(i)
        if others == null then List(labels(i)) else labels(i) :: others.toList
      }
    }.toSet

  /** The name field `i` has in `obj`: its own, else the first alias there; its own when missing */
  private def presentName(obj: ObjNode, i: Int): String = {
    val label = labels(i)
    val others = aliases(i)
    if others == null || obj.contains(label) then label else others.find(obj.contains).getOrElse(label)
  }

  /** Another name of field `i` in `obj` than `name`, or null */
  private def repeatedName(obj: ObjNode, i: Int, name: String): String | Null = {
    val others = aliases(i)
    if others == null then null else others.find(alias => alias != name && obj.contains(alias)).orNull
  }

  flattened.indices.foreach { i =>
    if flattened(i) && !instances(i).isInstanceOf[ProductRW[?]] then
      throw FormsonException(s"@flatten ${labels(i)} of $typeName needs a derived FormDataRW of a case class")
  }

  def parse(path: String, node: FormNode): T | ParseFailure = node match
    case obj: ObjNode =>
      val args = new Array[Any](labels.length)
      var errors: ParseErrors | Null = null
      var i = 0
      while i < labels.length && (errors == null || !errors.full) do {
        val label = presentName(obj, i)
        val repeated = repeatedName(obj, i, label)
        def pathOf(name: String) = if path.isEmpty then name else s"$path.$name"
        def keyPath = pathOf(label)
        val field =
          if flattened(i) || i == other then null
          else {
            val values = obj.get(label)
            val separator = delimiters(i)
            if values == null || separator == null then values else DelimitedValues.split(values, separator)
          }
        val value: Any | ParseFailure =
          if repeated != null then
            ParseFailure(pathOf(repeated), s"same field as ${FormDataRW.quoted(label)}, expected only one of them")
          else if i == other then OtherKeys.read(obj, knownNames)
          else if flattened(i) then
            // reads its fields from this object; its own default only when none of them are here
            defaults(i) match
              case Some(default) if !instances(i).matches(obj) => default()
              case _                                           => instances(i).parse(path, obj)
          else if field != null && !FormNode.isEmpty(field) then instances(i).parse(keyPath, field)
          else
            // missing or empty (`page=`): use a default, else report it; an empty value as the instance reads it
            defaults(i) match
              case Some(default) => default()
              case None =>
                instances(i).default match
                  case Some(value) => value
                  case None =>
                    if field == null then ParseFailure(keyPath, "missing")
                    else instances(i).parse(keyPath, field)
        value match
          case failure: ParseFailure => errors = ParseErrors.add(errors, failure)
          case _                     => args(i) = value
        i += 1
      }
      if errors != null then errors.failure else construct(args)
    case other => FormDataRW.wrongShape(path, typeName, null, other)

  def write(key: String, value: T, out: FormDataWriter): Unit = {
    val product = value.asInstanceOf[Product]
    var i = 0
    while i < labels.length do {
      val fieldKey = if flattened(i) then key else out.fieldKey(key, labels(i))
      val separator = delimiters(i)
      if i == other then
        OtherKeys.write(key, product.productElement(i).asInstanceOf[Map[String, Seq[FormValue]]], knownNames, out)
      else if separator == null then instances(i).write(fieldKey, product.productElement(i), out)
      else DelimitedValues.write(fieldKey, product.productElement(i), instances(i), separator, out)
      i += 1
    }
  }

  override def matches(node: FormNode): Boolean = node match
    case obj: ObjNode =>
      labels.indices.exists { i =>
        if flattened(i) then instances(i).matches(obj) else i != other && obj.contains(presentName(obj, i))
      }
    case _ => false
}

/** A `@delimited` field: one value per key, its items joined with a separator, like `tags=a,b,c` */
private[formson] object DelimitedValues {

  /** All the values, each split on `separator`, without empty items: `tags=a,b&tags=c,` is `a`, `b`, `c` */
  def split(node: FormNode, separator: String): FormNode = node match
    case s: SeqNode =>
      val items = Vector.newBuilder[FormValue]
      var simple = true
      var i = 0
      while simple && i < s.length do {
        val value = s.valueAt(i) match
          case FormValue.Str(text) => text
          case _                   => null
        if value == null then simple = false
        else {
          var start = 0
          while start <= value.length do {
            val end = value.indexOf(separator, start) match
              case -1    => value.length
              case found => found
            if end > start then items += FormValue.Str(value.substring(start, end))
            start = end + separator.length
          }
        }
        i += 1
      }
      if simple then ValuesNode(items.result()) else node // objects and files are read, and reported, as they are
    case other => other

  def write(key: String, value: Any, rw: FormDataRW[Any], separator: String, out: FormDataWriter): Unit = {
    val items = FormDataWriter(WriteOptions.default.withSeqNoBrackets)
    rw.write("", value, items)
    val written = items.result()
    if written.nonEmpty then {
      val values = written.get("") match
        case Some(values) if written.size == 1 => values
        case _ => throw FormsonException(s"@delimited $key must hold simple values, but was written as $written")
      val texts = values.map {
        case FormValue.Str(text) => text
        case other => throw FormsonException(s"@delimited $key must hold text, but holds ${FormDataRW.describe(other)}")
      }
      texts.foreach { item =>
        if item.isEmpty || item.contains(separator) then
          throw FormsonException(
            s"@delimited $key item ${FormDataRW.quoted(item)} can't be read back: " +
              s"it must not be empty or contain the separator ${FormDataRW.quoted(separator)}"
          )
      }
      out.add(key, FormValue.Str(texts.mkString(separator)))
    }
  }
}

/** An `@other` field: the fields no other field reads, keyed relative to their object, like `utm_source` or `f.x` */
private[formson] object OtherKeys {

  def read(obj: ObjNode, known: Set[String]): Map[String, Seq[FormValue]] = {
    val acc = mutable.LinkedHashMap.empty[String, mutable.ArrayBuffer[FormValue]]
    def add(key: String, value: FormValue): Unit = acc.getOrElseUpdate(key, mutable.ArrayBuffer.empty) += value
    // objects with dots; a sequence of simple values under its key, else each item with its index, so it reads back
    def render(key: String, node: FormNode): Unit = node match
      case v: ValueNode => add(key, v.value)
      case s: SeqNode =>
        val items = (0 until s.length).map(s(_))
        if items.forall(_.isInstanceOf[ValueNode]) then {
          val values = acc.getOrElseUpdate(key, mutable.ArrayBuffer.empty)
          items.foreach(item => values += item.asInstanceOf[ValueNode].value)
        } else items.zipWithIndex.foreach((item, i) => render(s"$key[$i]", item))
      case o: ObjNode => o.names.foreach(name => render(s"$key.$name", o.get(name).nn))
    obj.names.foreach(name => if !known.contains(name) then render(name, obj.get(name).nn))
    SeqMap.from(acc.iterator.map((key, values) => key -> values.toList))
  }

  /** Each key in the configured style, after `key`; a key that a field reads is an error, as it would be read twice */
  def write(key: String, values: Map[String, Seq[FormValue]], known: Set[String], out: FormDataWriter): Unit =
    values.foreach { (otherKey, otherValues) =>
      val segments = KeyScanner.segments(otherKey)
      if known.contains(segments.head) then
        throw FormsonException(s"@other key ${FormDataRW.quoted(otherKey)} is also read by a field")
      if KeyScanner.index(segments.head) != KeyScanner.NotAnIndex then
        throw FormsonException(s"@other key ${FormDataRW.quoted(otherKey)} can't start with an index")
      val fullKey = segments.foldLeft(key) { (acc, segment) =>
        if KeyScanner.index(segment) == KeyScanner.NotAnIndex then out.fieldKey(acc, segment) else s"$acc[$segment]"
      }
      otherValues.foreach(out.add(fullKey, _))
    }
}

/** A sum type with a case that has fields: an object with the case name under `key`, and the case's fields */
private[formson] final class SumRW[T](
    val typeName: String,
    key: String,
    labels: Array[String],
    cases: Array[FormDataRW[Any]],
    caseAliases: Map[String, String],
    fallback: String | Null,
    ordinal: T => Int
) extends FormDataRW[T] {

  /** Without aliases and fallback. Called by instances derived with Formson 0.26: keep the signature. */
  def this(
      typeName: String,
      key: String,
      labels: Array[String],
      cases: Array[FormDataRW[Any]],
      ordinal: T => Int
  ) = this(typeName, key, labels, cases, Map.empty, null, ordinal)

  private val caseRW =
    CaseNamesRW.of(FormDataRW.enumRW[Int](typeName, labels, labels.indices.toList, identity), caseAliases, fallback)

  def parse(path: String, node: FormNode): T | ParseFailure = node match
    case obj: ObjNode =>
      val keyPath = if path.isEmpty then key else s"$path.$key"
      val caseNode = obj.get(key)
      if caseNode == null then ParseFailure(keyPath, "missing")
      else
        caseRW.parse(keyPath, caseNode) match
          case failure: ParseFailure => failure
          case i => cases(i.asInstanceOf[Int]).parse(path, ObjWithout(obj, key)).asInstanceOf[T | ParseFailure]
    case other => FormDataRW.wrongShape(path, typeName, null, other)

  def write(k: String, value: T, out: FormDataWriter): Unit = {
    val i = ordinal(value)
    out.add(out.fieldKey(k, key), FormValue.Str(labels(i)))
    cases(i).write(k, value, out)
  }

  override def matches(node: FormNode): Boolean = node match
    case obj: ObjNode => obj.contains(key)
    case _            => false
}

/** A case without fields of a sum type, read from and written as only its discriminator */
private[formson] final class SingletonCaseRW(value: Any) extends FormDataRW[Any] {
  def parse(path: String, node: FormNode): Any | ParseFailure = value
  def write(key: String, value: Any, out: FormDataWriter): Unit = ()
  def typeName: String = value.toString
}

/** `left | right`: reads `right` when only it matches, else tries `left` first */
private[formson] final class UnionRW[T](left: FormDataRW[Any], right: FormDataRW[Any], isLeft: T => Boolean)
    extends FormDataRW[T] {

  def parse(path: String, node: FormNode): T | ParseFailure = {
    val leftMatches = left.matches(node)
    val rightMatches = right.matches(node)
    if !leftMatches && rightMatches then right.parse(path, node).asInstanceOf[T | ParseFailure]
    else
      left.parse(path, node) match
        case leftFailure: ParseFailure =>
          right.parse(path, node) match
            case rightFailure: ParseFailure =>
              if leftMatches && !rightMatches then leftFailure else UnionRW.merge(leftFailure, rightFailure)
            case value => value.asInstanceOf[T]
        case value => value.asInstanceOf[T]
  }

  def write(key: String, value: T, out: FormDataWriter): Unit =
    if isLeft(value) then left.write(key, value, out) else right.write(key, value, out)

  override def matches(node: FormNode): Boolean = left.matches(node) || right.matches(node)

  /** Of the leftmost member that has one, as members are tried in order */
  override def default: Option[T] = left.default.orElse(right.default).asInstanceOf[Option[T]]

  def typeName: String = s"${left.typeName} | ${right.typeName}"
}

private[formson] object UnionRW {

  /** One error when both members rejected the value at the same path, else the errors of both */
  private def merge(left: ParseFailure, right: ParseFailure): ParseFailure =
    (left.errors, right.errors) match
      case (Seq(l), Seq(r)) if l.path == r.path => ParseFailure(Seq(l.copy(msg = mergeMessages(l.msg, r.msg))))
      case (ls, rs) => ParseFailure((ls ++ rs.filterNot(ls.contains)).take(ParseErrors.MaxErrors))

  /** `expected Int, got "x"` and `expected Boolean, got "x"` are `expected Int or Boolean, got "x"` */
  private def mergeMessages(left: String, right: String): String = {
    val Expected = "expected "
    val (leftExpected, leftGot) = splitGot(left)
    val (rightExpected, rightGot) = splitGot(right)
    if left == right then left
    else if leftGot == rightGot && leftExpected.startsWith(Expected) && rightExpected.startsWith(Expected) then
      s"$leftExpected or ${rightExpected.stripPrefix(Expected)}$leftGot"
    else s"$left, or $right"
  }

  /** The message before and from its first `, got ` */
  private def splitGot(msg: String): (String, String) =
    msg.indexOf(", got ") match
      case -1 => (msg, "")
      case i  => msg.splitAt(i)
}

/** A type read from exactly one value of a key, and written as one value */
private[formson] abstract class SingleValueRW[T] extends FormDataRW[T] {

  def parse(path: String, node: FormNode): T | ParseFailure = node match
    case v: ValueNode => readValue(path, v.value)
    case s: SeqNode =>
      val length = s.length
      if length == 0 then ParseFailure(path, "missing")
      else if length > 1 then ParseFailure(path, s"expected one value, got $length values")
      else
        val value = s.valueAt(0)
        if value == null then FormDataRW.wrongShape(path, typeName, example, s(0)) else readValue(path, value)
    case o: ObjNode => FormDataRW.wrongShape(path, typeName, example, o)

  protected def readValue(path: String, value: FormValue): T | ParseFailure

  protected final def wrongValue(path: String, value: FormValue): ParseFailure =
    FormDataRW.wrongValue(path, FormDataRW.expectation(typeName, example), value)
}

/** A type written with `toString` and read from one text value with `read`; `None` is reported as "expected <name>" */
private[formson] final class FromStringRW[T](
    val typeName: String,
    override val example: String | Null,
    read: String => Option[T]
) extends SingleValueRW[T] {

  protected def readValue(path: String, value: FormValue): T | ParseFailure = value match
    case FormValue.Str(str) =>
      read(str) match
        case Some(result) => result
        case None         => wrongValue(path, value)
    case other => wrongValue(path, other)

  def write(key: String, value: T, out: FormDataWriter): Unit = out.add(key, FormValue.Str(value.toString))
}

/** An uploaded file */
private[formson] object FileRW extends SingleValueRW[FormFile] {
  def typeName: String = "file"

  protected def readValue(path: String, value: FormValue): FormFile | ParseFailure = value match
    case FormValue.File(file) => file
    case other                => wrongValue(path, other)

  def write(key: String, value: FormFile, out: FormDataWriter): Unit = out.add(key, FormValue.File(value))
}

/** Any one value, as it is */
private[formson] object AnyValueRW extends SingleValueRW[FormValue] {
  def typeName: String = "value"
  protected def readValue(path: String, value: FormValue): FormValue | ParseFailure = value
  def write(key: String, value: FormValue, out: FormDataWriter): Unit = out.add(key, value)
}

/** Raw bytes, like a part of a multipart form */
private[formson] object BytesRW extends SingleValueRW[Array[Byte]] {
  def typeName: String = "bytes"

  protected def readValue(path: String, value: FormValue): Array[Byte] | ParseFailure = value match
    case FormValue.ByteArray(bytes) => bytes
    case other                      => wrongValue(path, other)

  def write(key: String, value: Array[Byte], out: FormDataWriter): Unit = out.add(key, FormValue.ByteArray(value))
}

/** `inner`, with its own name and example in the type errors `inner` reports for its own key */
private[formson] final class DescribedRW[T](
    val inner: FormDataRW[T],
    val name: String | Null,
    val exampleText: String | Null
) extends FormDataRW[T] {

  def typeName: String = if name != null then name else inner.typeName
  override def example: String | Null = if exampleText != null then exampleText else inner.example
  override def default: Option[T] = inner.default
  override def matches(node: FormNode): Boolean = inner.matches(node)

  def parse(path: String, node: FormNode): T | ParseFailure =
    inner.parse(path, node) match
      case failure: ParseFailure => ParseFailure(failure.errors.map(e => if e.path == path then described(e) else e))
      case value                 => value

  def write(key: String, value: T, out: FormDataWriter): Unit = inner.write(key, value, out)

  /** "expected Int, got ..." from `inner` becomes "expected UserId, got ..." */
  private def described(error: ParseError): ParseError = {
    val innerPrefix = FormDataRW.expectation(inner.typeName, inner.example) + ", got "
    if error.msg.startsWith(innerPrefix) then
      error.copy(msg =
        FormDataRW.expectation(typeName, example) + ", got " + error.msg.substring(innerPrefix.length)
      )
    else error
  }
}

/** The errors of a failed parse, returned instead of thrown. Never a value of a parsed type. */
private[formson] final class ParseFailure(val errors: Seq[ParseError])

private[formson] object ParseFailure {
  def apply(errors: Seq[ParseError]): ParseFailure = new ParseFailure(errors)
  def apply(path: String, msg: String, value: Option[Any] = None): ParseFailure =
    new ParseFailure(Seq(ParseError(path, msg, value)))

  /** `f` of the value, or the failure */
  inline def map[A, B](parsed: A | ParseFailure)(inline f: A => B): B | ParseFailure =
    parsed match
      case failure: ParseFailure => failure
      case value                 => f(value.asInstanceOf[A])

  /** `f` of the value, which may fail too, or the failure */
  inline def flatMap[A, B](parsed: A | ParseFailure)(inline f: A => B | ParseFailure): B | ParseFailure =
    parsed match
      case failure: ParseFailure => failure
      case value                 => f(value.asInstanceOf[A])
}

/** Collects the errors of several values, to report them all at once. Created at the first failure, so a successful
  * parse allocates nothing. Holds at most `MaxErrors`, and callers stop when it is [[full]], so a malicious form with
  * many invalid values costs no more than a few.
  */
private final class ParseErrors {
  private val errors = mutable.ArrayBuffer.empty[ParseError]

  def full: Boolean = errors.length >= ParseErrors.MaxErrors

  def failure: ParseFailure = ParseFailure(errors.toSeq)
}

private object ParseErrors {
  val MaxErrors = 10

  /** `errors`, or new ones when null, with the errors of `failure` added */
  def add(errors: ParseErrors | Null, failure: ParseFailure): ParseErrors = {
    val acc = if errors == null then ParseErrors() else errors
    acc.errors ++= failure.errors.take(MaxErrors - acc.errors.length)
    acc
  }
}
