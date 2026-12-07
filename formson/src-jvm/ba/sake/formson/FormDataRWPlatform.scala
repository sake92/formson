package ba.sake.formson

import java.net.{URI, URL}
import scala.util.Try

private[formson] trait FormDataRWPlatform {

  given FormDataRW[URL] = FromStringRW("URL", "https://example.com", str => Try(URI(str).toURL).toOption)

  given given_FormDataRW_Path: FormDataRW[FormFile] = FormDataRW.fileRW
}
