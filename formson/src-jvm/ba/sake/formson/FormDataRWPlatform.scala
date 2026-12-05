package ba.sake.formson

import java.net.{URI, URL}
import scala.util.Try
import ba.sake.formson.FormData.*

private[formson] trait FormDataRWPlatform {

  given FormDataRW[URL] with {
    override def write(path: String, value: URL): FormData =
      FormDataRW[String].write(path, value.toString)

    override def parse(path: String, formData: FormData): URL =
      val str = FormDataRW[String].parse(path, formData)
      Try(URI(str).toURL).toOption.getOrElse(FormDataRW.typeError(path, "URL", str))
  }

  given given_FormDataRW_Path: FormDataRW[FormFile] = FormDataRW.fileRW
}
