package io.quarkus.infra.performance.graphics;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;

import org.apache.batik.transcoder.TranscoderException;
import org.apache.batik.transcoder.TranscoderInput;
import org.apache.batik.transcoder.TranscoderOutput;
import org.apache.batik.transcoder.image.ImageTranscoder;

import io.quarkus.logging.Log;

@ApplicationScoped
public class PngExporter {
  // Batik 1.19's CSS parser does not support CSS3 @font-face src descriptors with
  // url()/format()/local() function values. Since fonts are registered with Java's
  // GraphicsEnvironment, Batik resolves them by name without needing @font-face rules.
  private static final Pattern FONT_FACE_PATTERN = Pattern.compile(
      "@font-face\\s*\\{[^}]*\\}", Pattern.DOTALL);

  /**
   * Renders like Batik's PNGTranscoder, but hands the image back instead of encoding it. Batik's encoder always
   * writes 32-bit RGBA with weak compression; PngEncoder writes the same pixels in about half the space.
   */
  private static final class RenderingTranscoder extends ImageTranscoder {
    private BufferedImage image;

    @Override
    public BufferedImage createImage(int width, int height) {
      return new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    }

    @Override
    public void writeImage(BufferedImage image, TranscoderOutput output) {
      this.image = image;
    }
  }

  public void exportAsPng(Path svgFile) {
    if ((svgFile != null) && Files.isRegularFile(svgFile)) {
      Log.debugf("Exporting %s as PNG", svgFile);

      var pngFile = svgFile.resolveSibling(svgFile.getFileName().toString().replace(".svg", ".png"));

      try (var pngOutputStream = Files.newOutputStream(pngFile)) {
        var svgContent = Files.readString(svgFile);
        var sanitized = FONT_FACE_PATTERN.matcher(svgContent).replaceAll("");
        var transcoderInput = new TranscoderInput(new StringReader(sanitized));
        transcoderInput.setURI(svgFile.toUri().toString());

        // A new transcoder each time, since it keeps the rendered image as state
        var transcoder = new RenderingTranscoder();
        transcoder.transcode(transcoderInput, new TranscoderOutput());
        PngEncoder.write(transcoder.image, pngOutputStream);
      }
      catch (TranscoderException | IOException e) {
        throw new ExportException(e);
      }
    }
  }
}
