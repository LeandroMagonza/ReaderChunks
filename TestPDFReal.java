import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor;
import com.itextpdf.kernel.pdf.canvas.parser.listener.LocationTextExtractionStrategy;
import com.itextpdf.kernel.pdf.PdfPage;
import com.itextpdf.kernel.pdf.PdfResources;
import com.itextpdf.kernel.pdf.PdfName;
import com.itextpdf.kernel.pdf.PdfStream;
import com.itextpdf.kernel.pdf.xobject.PdfImageXObject;

import java.io.File;
import java.io.FileWriter;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/**
 * Real test for pdfconimagenes.pdf - extract text and images properly
 */
public class TestPDFReal {

    static class ImageInfo {
        String hash;
        String fileName;
        String description;
        int pageNumber;

        ImageInfo(String hash, String fileName, String description, int pageNumber) {
            this.hash = hash;
            this.fileName = fileName;
            this.description = description;
            this.pageNumber = pageNumber;
        }
    }

    public static void main(String[] args) {
        String pdfPath = "pdfconimagenes.pdf";
        String outputDir = "extracted_images";
        String outputFile = "pdfconimagenes_REAL_extracted.txt";

        System.out.println("=== PROCESAMIENTO REAL DEL PDF ===");
        System.out.println("Archivo: " + pdfPath);

        try {
            // Create output directory for images
            File imgDir = new File(outputDir);
            if (!imgDir.exists()) {
                imgDir.mkdirs();
            }

            // Initialize PDF reader
            PdfReader reader = new PdfReader(pdfPath);
            reader.setUnethicalReading(true); // Allow damaged PDFs

            PdfDocument pdfDoc = new PdfDocument(reader);

            System.out.println("PDF abierto exitosamente");
            System.out.println("Total de páginas: " + pdfDoc.getNumberOfPages());

            // Extract images and text
            List<ImageInfo> images = new ArrayList<>();
            StringBuilder fullContent = new StringBuilder();

            fullContent.append("📖 Documento Real Procesado con iText7\n\n");
            fullContent.append("Archivo: ").append(pdfPath).append("\n");
            fullContent.append("Total de páginas: ").append(pdfDoc.getNumberOfPages()).append("\n");
            fullContent.append("Procesado el: ").append(new java.util.Date()).append("\n\n");

            int totalPages = pdfDoc.getNumberOfPages();
            int successfulPages = 0;
            int totalImagesFound = 0;

            // Process each page (limit to first 50 for testing)
            int maxPages = Math.min(50, totalPages);
            System.out.println("Procesando primeras " + maxPages + " páginas...");

            for (int i = 1; i <= maxPages; i++) {
                try {
                    System.out.println("Procesando página " + i + "...");

                    PdfPage page = pdfDoc.getPage(i);

                    // Extract text from page
                    String pageText = "";
                    try {
                        pageText = PdfTextExtractor.getTextFromPage(page, new LocationTextExtractionStrategy());
                    } catch (Exception e) {
                        System.err.println("Error extrayendo texto de página " + i + ": " + e.getMessage());
                    }

                    // Extract images from page
                    List<ImageInfo> pageImages = extractImagesFromPage(page, i, imgDir);
                    images.addAll(pageImages);
                    totalImagesFound += pageImages.size();

                    // Add page content to output
                    fullContent.append("=== PÁGINA ").append(i).append(" ===\n");

                    // Add image markers first
                    for (ImageInfo img : pageImages) {
                        fullContent.append("[IMG:").append(img.hash).append(":").append(img.description).append("]\n");
                        System.out.println("  Imagen extraída: " + img.fileName);
                    }

                    // Add text content
                    if (pageText != null && !pageText.trim().isEmpty()) {
                        fullContent.append("\nTexto:\n");
                        fullContent.append(pageText.trim()).append("\n\n");
                        successfulPages++;
                        System.out.println("  Texto: " + pageText.trim().length() + " caracteres");
                    } else {
                        if (pageImages.isEmpty()) {
                            fullContent.append("(Sin contenido extraíble)\n\n");
                        } else {
                            fullContent.append("(Solo imágenes)\n\n");
                        }
                        System.out.println("  Sin texto extraíble");
                    }

                } catch (Exception e) {
                    System.err.println("Error procesando página " + i + ": " + e.getMessage());
                    fullContent.append("=== PÁGINA ").append(i).append(" ===\n");
                    fullContent.append("(Error al procesar esta página: ").append(e.getMessage()).append(")\n\n");
                }
            }

            // Add summary
            fullContent.append("\n=== RESUMEN DEL PROCESAMIENTO ===\n");
            fullContent.append("Páginas con texto exitosamente extraído: ").append(successfulPages).append("\n");
            fullContent.append("Total de imágenes extraídas: ").append(totalImagesFound).append("\n");
            fullContent.append("Directorio de imágenes: ").append(outputDir).append("\n\n");

            // Add image list
            if (!images.isEmpty()) {
                fullContent.append("=== LISTA DE IMÁGENES EXTRAÍDAS ===\n");
                for (ImageInfo img : images) {
                    fullContent.append("- ").append(img.fileName)
                            .append(" (Página ").append(img.pageNumber)
                            .append(", Hash: ").append(img.hash).append(")\n");
                }
                fullContent.append("\n");
            }

            fullContent.append("📝 Nota: Las marcas [IMG:hash:descripción] indican la ubicación de las imágenes extraídas.\n");
            fullContent.append("Las imágenes están guardadas en la carpeta '").append(outputDir).append("'.\n");

            // Write to file
            try (FileWriter writer = new FileWriter(outputFile)) {
                writer.write(fullContent.toString());
            }

            System.out.println("\n=== PROCESAMIENTO COMPLETADO ===");
            System.out.println("Archivo generado: " + outputFile);
            System.out.println("Páginas procesadas: " + maxPages + " de " + totalPages);
            System.out.println("Páginas con texto: " + successfulPages);
            System.out.println("Imágenes extraídas: " + totalImagesFound);
            System.out.println("Directorio de imágenes: " + outputDir);
            System.out.println("Tamaño del contenido: " + fullContent.length() + " caracteres");

            pdfDoc.close();

        } catch (Exception e) {
            System.err.println("Error procesando PDF: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static List<ImageInfo> extractImagesFromPage(PdfPage page, int pageNumber, File outputDir) {
        List<ImageInfo> images = new ArrayList<>();

        try {
            PdfResources resources = page.getResources();
            if (resources != null) {
                for (PdfName name : resources.getResourceNames()) {
                    try {
                        com.itextpdf.kernel.pdf.PdfObject obj = resources.getResourceObject(PdfName.XObject, name);

                        if (obj != null && obj.isStream()) {
                            PdfStream stream = (PdfStream) obj;

                            if (PdfName.Image.equals(stream.getAsName(PdfName.Subtype))) {
                                try {
                                    // Create image object
                                    PdfImageXObject imageXObject = new PdfImageXObject(stream);

                                    // Generate unique filename
                                    String hash = generateImageHash(name.getValue() + "_page" + pageNumber);
                                    String fileName = "img_" + hash + "_page" + pageNumber + ".png";
                                    File imageFile = new File(outputDir, fileName);

                                    // Save image
                                    try (FileOutputStream fos = new FileOutputStream(imageFile)) {
                                        fos.write(imageXObject.getImageBytes());
                                    }

                                    String description = "Imagen de página " + pageNumber + " (" + fileName + ")";
                                    images.add(new ImageInfo(hash, fileName, description, pageNumber));

                                } catch (Exception e) {
                                    System.err.println("Error extrayendo imagen " + name.getValue() + " de página " + pageNumber + ": " + e.getMessage());
                                }
                            }
                        }
                    } catch (Exception e) {
                        // Continue with next resource
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("Error accediendo a recursos de página " + pageNumber + ": " + e.getMessage());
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
            return sb.toString().substring(0, 8);
        } catch (NoSuchAlgorithmException e) {
            return "img_" + System.currentTimeMillis();
        }
    }
}