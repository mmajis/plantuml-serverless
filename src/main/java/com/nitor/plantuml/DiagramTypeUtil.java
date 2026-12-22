package com.nitor.plantuml;

import com.nitor.plantuml.lambda.DiagramType;
import net.sourceforge.plantuml.FileFormat;

final class DiagramTypeUtil {

  private DiagramTypeUtil() {
  }

  static FileFormat asFileFormat(DiagramType diagramType) {
    switch (diagramType) {
      case IMAGE_SVG_XML:
        return FileFormat.SVG;
      case TEXT_PLAIN:
        return FileFormat.UTXT;
      case IMAGE_PNG:
      default:
        return FileFormat.PNG;
    }
  }
}
