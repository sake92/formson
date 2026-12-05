package ba.sake.formson

private[formson] trait FormDataRWPlatform {

  given given_FormDataRW_File: FormDataRW[FormFile] = FormDataRW.fileRW
}
