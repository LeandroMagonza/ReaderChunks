import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDResources;
import com.tom_roush.pdfbox.pdmodel.graphics.PDXObject;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;
import com.tom_roush.pdfbox.text.PDFTextStripper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Test PDFBox image extraction - simulates exact Android PDFTextExtractorImpl logic
 */
public class TestPDFBoxImageExtraction {

    static class ImageInfo {
        String hash;
        String fileName;
        int pageNumber;

        ImageInfo(String hash, String fileName, int pageNumber) {
            this.hash = hash;
            this.fileName = fileName;
            this.pageNumber = pageNumber;
        }
    }

    public static void main(String[] args) {
        String pdfPath = "pdfconimagenes.pdf";
        String outputDir = "pdfbox_extracted_images";
        String outputFile = "pdfbox_extraction_result.txt";

        System.out.println("=== TESTING PDFBOX IMAGE EXTRACTION (Android Logic) ===");
        System.out.println("PDF: " + pdfPath);

        try {
            // Create output directory
            File imgDir = new File(outputDir);
            if (!imgDir.exists()) {
                imgDir.mkdirs();
            }

            // Load PDF with PDFBox
            File pdfFile = new File(pdfPath);
            PDDocument document = PDDocument.load(pdfFile);

            System.out.println("PDF loaded successfully");
            System.out.println("Total pages: " + document.getNumberOfPages());

            // Extract images (same logic as Android)
            List<ImageInfo> images = extractImages(document, imgDir);

            System.out.println("\n=== IMAGE EXTRACTION RESULTS ===");
            System.out.println("Total images extracted: " + images.size());
            System.out.println("Output directory: " + outputDir);

            // Extract text with image markers
            String textResult = extractTextWithMarkers(document, images);

            // Write to file
            try (FileWriter writer = new FileWriter(outputFile)) {
                writer.write(textResult);
            }

            System.out.println("Text file created: " + outputFile);

            document.close();

        } catch (Exception e) {
            System.err.println("ERROR: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static List<ImageInfo> extractImages(PDDocument document, File imagesDir) {
        List<ImageInfo> images = new ArrayList<>();

        try {
            int totalPages = document.getNumberOfPages();
            int maxPagesToProcess = Math.min(50, totalPages);

            System.out.println("\n=== EXTRACTING IMAGES ===");
            System.out.println("Processing first " + maxPagesToProcess + " pages");

            int pagesWithResources = 0;
            int xObjectsFound = 0;
            int imagesFound = 0;
            int imagesSaved = 0;

            for (int pageNum = 1; pageNum <= maxPagesToProcess; pageNum++) {
                try {
                    PDPage page = document.getPage(pageNum - 1); // 0-based index

                    if (page == null) {
                        System.err.println("Page " + pageNum + " is null");
                        continue;
                    }

                    PDResources resources = page.getResources();

                    if (resources != null) {
                        pagesWithResources++;
                        Iterable<com.tom_roush.pdfbox.cos.COSName> xObjectNames = resources.getXObjectNames();
                        int xObjectCountOnPage = 0;

                        for (com.tom_roush.pdfbox.cos.COSName name : xObjectNames) {
                            xObjectCountOnPage++;
                            xObjectsFound++;

                            try {
                                PDXObject xObject = resources.getXObject(name);

                                if (xObject instanceof PDImageXObject) {
                                    imagesFound++;
                                    PDImageXObject image = (PDImageXObject) xObject;

                                    // Debug: log detected image
                                    if (pageNum <= 20) {
                                        System.out.println("Page " + pageNum + ": Found PDImageXObject #" + imagesFound +
                                                         " - " + image.getWidth() + "x" + image.getHeight());
                                    }

                                    try {
                                        // Validate image before processing
                                        if (image.getWidth() > 0 && image.getHeight() > 0) {
                                            // Generate unique hash for image
                                            String imageHash = generateImageHash(image);
                                            String fileName = imageHash + ".jpg";

                                            File imageFile = new File(imagesDir, fileName);

                                            // Save image if not already exists
                                            if (!imageFile.exists()) {
                                                System.out.println("  Attempting to save: " + fileName);
                                                saveImage(image, imageFile);
                                            }

                                            // Only add if image was successfully saved
                                            if (imageFile.exists() && imageFile.length() > 0) {
                                                images.add(new ImageInfo(imageHash, fileName, pageNum));
                                                imagesSaved++;
                                                System.out.println("  ✓ Successfully saved: " + fileName +
                                                                 " (" + imageFile.length() + " bytes)");
                                            } else {
                                                System.err.println("  ✗ Failed to save: " + fileName);
                                            }
                                        } else {
                                            System.err.println("Page " + pageNum + ": Invalid dimensions: " +
                                                             image.getWidth() + "x" + image.getHeight());
                                        }
                                    } catch (Exception e) {
                                        System.err.println("Page " + pageNum + ": ERROR processing image: " + e.getMessage());
                                    }
                                } else {
                                    // XObject is not an image
                                    if (pageNum <= 20) {
                                        System.out.println("Page " + pageNum + ": XObject is NOT an image: " +
                                                         xObject.getClass().getSimpleName());
                                    }
                                }
                            } catch (Exception e) {
                                if (pageNum <= 20) {
                                    System.err.println("Page " + pageNum + ": ERROR getting XObject: " + e.getMessage());
                                }
                            }
                        }

                        if (xObjectCountOnPage > 0 && pageNum <= 20) {
                            System.out.println("Page " + pageNum + " has " + xObjectCountOnPage + " XObjects total");
                        }
                    }
                } catch (Exception e) {
                    System.err.println("ERROR accessing page " + pageNum + ": " + e.getMessage());
                }
            }

            System.out.println("\n=== EXTRACTION SUMMARY ===");
            System.out.println("Pages with resources: " + pagesWithResources);
            System.out.println("Total XObjects found: " + xObjectsFound);
            System.out.println("Images detected: " + imagesFound);
            System.out.println("Images successfully saved: " + imagesSaved);

        } catch (Exception e) {
            System.err.println("ERROR in image extraction: " + e.getMessage());
            e.printStackTrace();
        }

        return images;
    }

    private static String generateImageHash(PDImageXObject image) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");

            // Try to get raw image bytes for unique hash
            InputStream imageStream = null;
            try {
                imageStream = image.createInputStream();

                // Read image data in chunks and update digest
                byte[] buffer = new byte[8192];
                int bytesRead;
                while ((bytesRead = imageStream.read(buffer)) != -1) {
                    md.update(buffer, 0, bytesRead);
                }

                byte[] hash = md.digest();
                StringBuilder sb = new StringBuilder();
                for (byte b : hash) {
                    sb.append(String.format("%02x", b));
                }
                return sb.toString();
            } finally {
                if (imageStream != null) {
                    try {
                        imageStream.close();
                    } catch (Exception e) {
                        // Ignore close errors
                    }
                }
            }
        } catch (Exception e) {
            // Fallback: use metadata-based hash with timestamp for uniqueness
            System.err.println("Failed to generate content-based hash, using fallback: " + e.getMessage());
            try {
                MessageDigest md = MessageDigest.getInstance("MD5");
                String imageInfo = image.getWidth() + "x" + image.getHeight() + "_" +
                                 image.getBitsPerComponent() + "_" + System.nanoTime();
                byte[] hash = md.digest(imageInfo.getBytes());
                StringBuilder sb = new StringBuilder();
                for (byte b : hash) {
                    sb.append(String.format("%02x", b));
                }
                return sb.toString();
            } catch (Exception e2) {
                return "img_" + System.currentTimeMillis();
            }
        }
    }

    private static void saveImage(PDImageXObject image, File outputFile) {
        FileOutputStream fos = null;
        try {
            // Get image as BufferedImage (PDFBox handles conversion)
            // This doesn't work in desktop PDFBox, so we'll try raw bytes
            try {
                byte[] imageBytes = image.getImage().getData().getData();

                fos = new FileOutputStream(outputFile);
                fos.write(imageBytes);

            } catch (Exception e) {
                System.err.println("Error saving image (raw bytes failed): " + e.getMessage());
                throw e;
            }

        } catch (Exception e) {
            System.err.println("Error saving image " + outputFile.getName() + ": " + e.getMessage());
            // Clean up failed file
            if (outputFile.exists()) {
                outputFile.delete();
            }
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (Exception e) {
                    System.err.println("Error closing file stream: " + e.getMessage());
                }
            }
        }
    }

    private static String extractTextWithMarkers(PDDocument document, List<ImageInfo> images) throws Exception {
        // Group images by page
        Map<Integer, List<ImageInfo>> imagesByPage = new HashMap<>();
        for (ImageInfo img : images) {
            imagesByPage.computeIfAbsent(img.pageNumber, k -> new ArrayList<>()).add(img);
        }

        // Use PDFTextStripper
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setSortByPosition(true);

        StringBuilder result = new StringBuilder();

        for (int i = 1; i <= Math.min(50, document.getNumberOfPages()); i++) {
            // Add image markers at start of page
            List<ImageInfo> pageImages = imagesByPage.get(i);
            if (pageImages != null && !pageImages.isEmpty()) {
                for (ImageInfo img : pageImages) {
                    result.append("[IMG:").append(img.hash).append(":Imagen de la página ").append(i).append("]\n");
                }
            }

            // Extract text from page
            stripper.setStartPage(i);
            stripper.setEndPage(i);
            String pageText = stripper.getText(document);

            if (pageText != null && !pageText.trim().isEmpty()) {
                result.append(pageText.trim()).append("\n\n");
            }
        }

        return result.toString();
    }
}
