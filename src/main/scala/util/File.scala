package util

import org.yaml.snakeyaml.Yaml

import java.io._
import java.nio.file._
import scala.jdk.CollectionConverters.CollectionHasAsScala

object File {
  def getSubDirPath(path: String): Seq[String] = {
    val file = new File(path)
    file.listFiles().filter(_.isDirectory).map(_.getPath)
  }

  def getFilePath(path: String): Seq[String] = {
    val file = new File(path)
    file.listFiles().filter(_.isFile).map(_.getPath)
  }

  def getAllFilePath(file: File): Seq[String] = {
    if(file.isDirectory){
      val subFiles = file.listFiles()
      subFiles.flatMap(getAllFilePath).toSeq
    } else {
      Seq(file.getPath)
    }
  }

  def getAllFilePath(path: String): Seq[String] = {
    val file = new File(path)
    getAllFilePath(file)
  }

  def puplGetSrc(path: String, index: String): List[String] = {
    val filePath = Paths.get(path+"/src_files.yml")
    val inputStream = Files.newInputStream(filePath)
    val yaml = new Yaml()
    val data = yaml.load(inputStream).asInstanceOf[java.util.Map[String, Any]]
    val design = data.get(index).asInstanceOf[java.util.Map[String, Any]]
    val files = design.get("files").asInstanceOf[java.util.List[String]].asScala
    files.map{s => s"$path/$s"}.toList
  }
}
