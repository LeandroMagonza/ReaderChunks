import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor;
import com.itextpdf.kernel.pdf.canvas.parser.listener.LocationTextExtractionStrategy;
import com.itextpdf.kernel.pdf.PdfPage;
import com.itextpdf.kernel.pdf.xobject.PdfImageXObject;
import com.itextpdf.kernel.pdf.PdfResources;
import com.itextpdf.io.image.ImageDataFactory;

import java.io.FileWriter;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

public class TestPDFWithImageMarkers {

    static class ImageInfo {
        String hash;
        String description;
        int pageNumber;

        ImageInfo(String hash, String description, int pageNumber) {
            this.hash = hash;
            this.description = description;
            this.pageNumber = pageNumber;
        }
    }

    public static void main(String[] args) {
        String inputPdf = "pdfconimagenes.pdf";
        String outputFile = "pdfconimagenes_with_markers.txt";

        try {
            System.out.println("=== PROCESANDO PDF CON iText7 y marcas de imagen ===");
            System.out.println("Archivo: " + inputPdf);

            // Initialize PDF reader
            PdfReader reader = new PdfReader(inputPdf);
            reader.setUnethicalReading(true); // Allow damaged PDFs

            PdfDocument pdfDoc = new PdfDocument(reader);

            System.out.println("PDF abierto exitosamente");
            System.out.println("Páginas: " + pdfDoc.getNumberOfPages());

            // Extract images first
            List<ImageInfo> images = extractImages(pdfDoc);
            System.out.println("Imágenes encontradas: " + images.size());

            // Extract text with image markers
            StringBuilder fullContent = new StringBuilder();
            fullContent.append("📖 Documento procesado con iText7\n\n");
            fullContent.append("Este PDF fue procesado con iText7 e incluye marcas de imágenes.\n");
            fullContent.append("Total de páginas: ").append(pdfDoc.getNumberOfPages()).append("\n");
            fullContent.append("Total de imágenes: ").append(images.size()).append("\n\n");

            // Group images by page
            Map<Integer, List<ImageInfo>> imagesByPage = new HashMap<>();
            for (ImageInfo img : images) {
                imagesByPage.computeIfAbsent(img.pageNumber, k -> new ArrayList<>()).add(img);
            }

            fullContent.append("=== CONTENIDO DEL DOCUMENTO ===\n\n");

            // Process each page
            for (int i = 1; i <= pdfDoc.getNumberOfPages(); i++) {
                try {
                    fullContent.append("--- Página ").append(i).append(" ---\n\n");

                    // Add image markers at the beginning of each page
                    List<ImageInfo> pageImages = imagesByPage.get(i);
                    if (pageImages != null && !pageImages.isEmpty()) {
                        for (ImageInfo img : pageImages) {
                            fullContent.append("[IMG:").append(img.hash).append(":").append(img.description).append("]\n\n");
                        }
                    }

                    // Extract text from page
                    String pageText = PdfTextExtractor.getTextFromPage(
                        pdfDoc.getPage(i),
                        new LocationTextExtractionStrategy()
                    );

                    if (pageText != null && !pageText.trim().isEmpty()) {
                        fullContent.append(pageText.trim()).append("\n\n");
                        System.out.println("Página " + i + ": " + pageText.trim().length() + " caracteres de texto");
                    } else {
                        System.out.println("Página " + i + ": Sin texto extraíble");
                        if (pageImages == null || pageImages.isEmpty()) {
                            fullContent.append("(Esta página no contiene texto extraíble)\n\n");
                        }
                    }

                } catch (Exception e) {
                    System.err.println("Error procesando página " + i + ": " + e.getMessage());
                    fullContent.append("(Error al procesar esta página)\n\n");
                }
            }

            fullContent.append("\n📝 Nota: Las marcas [IMG:hash:descripción] indican dónde se encontraron imágenes en el documento original.\n");

            // Write to file
            try (FileWriter writer = new FileWriter(outputFile)) {
                writer.write(fullContent.toString());
            }

            System.out.println("\n=== PROCESAMIENTO COMPLETADO ===");
            System.out.println("Archivo generado: " + outputFile);
            System.out.println("Tamaño del contenido: " + fullContent.length() + " caracteres");

            pdfDoc.close();

        } catch (Exception e) {
            System.err.println("Error procesando PDF: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static List<ImageInfo> extractImages(PdfDocument pdfDoc) {
        List<ImageInfo> images = new ArrayList<>();

        try {
            for (int i = 1; i <= pdfDoc.getNumberOfPages(); i++) {
                try {
                    PdfPage page = pdfDoc.getPage(i);
                    PdfResources resources = page.getResources();

                    if (resources != null) {
                        for (com.itextpdf.kernel.pdf.PdfName name : resources.getResourceNames()) {
                            try {
                                com.itextpdf.kernel.pdf.PdfObject obj = resources.getResourceObject(
                                    com.itextpdf.kernel.pdf.PdfName.XObject, name);

                                if (obj != null && obj.isStream()) {
                                    com.itextpdf.kernel.pdf.PdfStream stream = (com.itextpdf.kernel.pdf.PdfStream) obj;

                                    if (com.itextpdf.kernel.pdf.PdfName.Image.equals(
                                        stream.getAsName(com.itextpdf.kernel.pdf.PdfName.Subtype))) {

                                        String imageHash = generateImageHash(name.getValue() + "_page" + i);
                                        String description = "Imagen de la página " + i;

                                        images.add(new ImageInfo(imageHash, description, i));
                                        System.out.println("Imagen encontrada en página " + i + ": " + imageHash);
                                    }
                                }
                            } catch (Exception e) {
                                System.err.println("Error procesando objeto en página " + i + ": " + e.getMessage());
                            }
                        }
                    }
                } catch (Exception e) {
                    System.err.println("Error procesando página " + i + " para imágenes: " + e.getMessage());
                }
            }
        } catch (Exception e) {
            System.err.println("Error general extrayendo imágenes: " + e.getMessage());
        }

        return images;
    }

    private static String generateImageHash(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] hash = md.digest(input.getBytes());
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString().substring(0, 8); // Short hash
        } catch (NoSuchAlgorithmException e) {
            return "img_" + System.currentTimeMillis();
        }
    }
}