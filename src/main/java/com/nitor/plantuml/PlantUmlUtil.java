package com.nitor.plantuml;

import com.google.gson.Gson;
import com.nitor.plantuml.lambda.DiagramType;
import com.nitor.plantuml.lambda.SyntaxCheckResult;
import com.nitor.plantuml.lambda.exception.BadRequestException;
import net.sourceforge.plantuml.FileFormat;
import net.sourceforge.plantuml.FileFormatOption;
import net.sourceforge.plantuml.SourceStringReader;
import net.sourceforge.plantuml.code.AsciiEncoder;
import net.sourceforge.plantuml.preproc.Defines;
import net.sourceforge.plantuml.servlet.utility.UmlExtractor;
import net.sourceforge.plantuml.syntax.SyntaxChecker;
import net.sourceforge.plantuml.syntax.SyntaxResult;
import net.sourceforge.plantuml.utils.LineLocation;
import net.sourceforge.plantuml.version.Version;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class PlantUmlUtil {

  static {
    // Must run before any other PlantUML class is used.
    PlantUmlSecurity.enforceSandbox();
  }

  private static final Logger logger = LogManager.getLogger(PlantUmlUtil.class);
  private static final Gson GSON = new Gson();
  private static final Pattern REMOTE_INCLUDE = Pattern.compile("!include(_many|_once)?\\s*https?://");

  public static final String DIAGRAM_TYPE_UNKNOWN = "UNKNOWN";
  public static final String NOETAG = "NOETAG";

  /**
   * Longest accepted encoded diagram (the last path segment). API Gateway already rejects longer
   * URLs; this protects other entry points too.
   */
  public static final int MAX_ENCODED_LENGTH = 16 * 1024;

  /**
   * Longest accepted decoded diagram source. Deflate expands up to about 1000 times, so a URL of a
   * few hundred characters can decode to hundreds of kilobytes of text. PlantUML's decoder gives up
   * a little above 1 MiB on its own; this limit is lower so that it applies first. Even large
   * generated diagrams are far below it.
   */
  public static final int MAX_DECODED_LENGTH = 512 * 1024;

  /**
   * Config lines PlantUML applies to every diagram, as if they followed the @start line. They don't
   * shift the line numbers reported for errors. There is no Graphviz binary in the deployment, so
   * every diagram uses the built-in Smetana layout engine.
   */
  static final List<String> DIAGRAM_CONFIG = List.of("!pragma layout smetana");

  /** Changes when the image's code, themes, PlantUML or fonts do. Empty outside the image. */
  private static final String IMAGE_REVISION = readImageRevision();

  private static String readImageRevision() {
    try (InputStream in = PlantUmlUtil.class.getResourceAsStream("/image-revision")) {
      return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.US_ASCII).trim();
    } catch (IOException e) {
      throw new UncheckedIOException("failed to read the image revision", e);
    }
  }

  public SourceStringReader readDiagram(String encodedUml) {
    String uml = decodeUml(encodedUml);
    return new SourceStringReader(Defines.createEmpty(), uml, DIAGRAM_CONFIG);
  }

  public String getEtag(String encodedUml, String typeIdentifier) {
    String uml = decodeUml(encodedUml);
    if (REMOTE_INCLUDE.matcher(uml).find()) {
      return NOETAG;
    }
    try {
      MessageDigest msgDigest = MessageDigest.getInstance("SHA-256");
      byte[] digest = msgDigest.digest(uml.getBytes(StandardCharsets.UTF_8));
      return typeIdentifier + Version.etag() + IMAGE_REVISION + new AsciiEncoder().encode(digest);
    } catch (NoSuchAlgorithmException e) {
      logger.error("failed to digest uml", e);
      return NOETAG;
    }
  }

  public ByteArrayOutputStream renderDiagram(SourceStringReader reader, DiagramType diagramType) throws IOException {
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    reader.outputImage(baos, new FileFormatOption(DiagramTypeUtil.asFileFormat(diagramType), true));
    return baos;
  }

  /**
   * Returns PlantUML's short diagram description, for example "(2 participants)". The /map route
   * has always returned this text rather than a cmapx image map (decision D7: kept as is).
   */
  public String renderImageMap(SourceStringReader reader) throws IOException {
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    return reader.outputImage(baos, new FileFormatOption(FileFormat.PNG, true)).getDescription();
  }

  public SyntaxCheckResult checkSyntax(String encodedUml) {
    String uml = decodeUml(encodedUml);
    SyntaxResult syntaxResult = SyntaxChecker.checkSyntax(uml);
    String diagramType = syntaxResult.getDiagramType() != null
        ? syntaxResult.getDiagramType().name() : DIAGRAM_TYPE_UNKNOWN;
    LineLocation lineLoc = syntaxResult.getLineLocation();
    int lineLocationPos = lineLoc != null ? lineLoc.getPosition() : -1;
    SyntaxCheckResult result = new SyntaxCheckResult(syntaxResult.isError(), diagramType,
        String.valueOf(lineLocationPos), new ArrayList<>(syntaxResult.getErrors()));
    if (logger.isDebugEnabled()) {
      logger.debug("Syntax check result: {}", GSON.toJson(result));
    }
    return result;
  }

  public String decodeUml(String encodedUml) {
    if (encodedUml == null) {
      throw badRequest("Missing encoded UML in request path");
    }
    if (encodedUml.length() > MAX_ENCODED_LENGTH) {
      throw badRequest(String.format("Encoded UML is longer than %d characters", MAX_ENCODED_LENGTH));
    }
    String encoded = encodedUml;
    if (encoded.length() > 10) {
      int period = encoded.indexOf('.');
      if (period > encoded.length() - 10) {
        encoded = encoded.substring(0, period);
      }
    }
    String uml;
    try {
      uml = UmlExtractor.getUmlSource(encoded);
    } catch (IllegalArgumentException iae) {
      throw badRequest(String.format("Could not decode UML from request path: %s", encodedUml), iae);
    }
    if (uml.length() > MAX_DECODED_LENGTH) {
      throw badRequest(String.format("Decoded UML is longer than %d characters", MAX_DECODED_LENGTH));
    }
    return uml;
  }

  private static BadRequestException badRequest(String message) {
    return badRequest(message, null);
  }

  private static BadRequestException badRequest(String message, Throwable cause) {
    SyntaxCheckResult result = new SyntaxCheckResult(true, DIAGRAM_TYPE_UNKNOWN, "0", List.of(message));
    return new BadRequestException(GSON.toJson(result), cause);
  }
}
