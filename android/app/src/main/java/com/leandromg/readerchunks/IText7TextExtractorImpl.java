package com.leandromg.readerchunks;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.util.Log;

import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfReader;
import com.itextpdf.kernel.pdf.canvas.parser.PdfTextExtractor;
import com.itextpdf.kernel.pdf.canvas.parser.listener.LocationTextExtractionStrategy;
import com.itextpdf.kernel.pdf.PdfPage;
import com.itextpdf.kernel.pdf.PdfResources;
import com.itextpdf.kernel.pdf.PdfName;
import com.itextpdf.kernel.pdf.PdfStream;
import com.itextpdf.kernel.pdf.xobject.PdfImageXObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/**
 * PDF text extractor implementation using iText7 as fallback for problematic PDFs
 * Uses the same directory structure and format as PDFBox implementation
 */
public class IText7TextExtractorImpl implements TextExtractor {

    private static class ImageInfo {
        String hash;
        String fileName;
        int pageNumber;

        ImageInfo(String hash, String fileName, int pageNumber) {
            this.hash = hash;
            this.fileName = fileName;
            this.pageNumber = pageNumber;
        }
    }

    @Override
    public String extractTextFromUri(Context context, Uri uri) throws IOException {
        // Default implementation without image extraction
        return extractTextFromUri(context, uri, null);
    }

    @Override
    public String extractTextFromUri(Context context, Uri uri, String bookId) throws IOException {
        // Defensive check: this extractor should never be called for web URLs
        String scheme = uri.getScheme();
        if ("http".equals(scheme) || "https".equals(scheme)) {
            throw new IOException("IText7TextExtractorImpl cannot handle web URLs: " + uri.toString());
        }

        Log.d("IText7Extractor", "Starting iText7 PDF extraction for: " + uri.toString());
        if (bookId != null) {
            Log.d("IText7Extractor", "Book ID provided: " + bookId);
        }

        InputStream inputStream = null;
        PdfDocument pdfDoc = null;

        try {
            inputStream = context.getContentResolver().openInputStream(uri);
            if (inputStream == null) {
                throw new IOException("No se pudo abrir el archivo PDF");
            }

            // Try to open PDF with iText7
            PdfReader reader = new PdfReader(inputStream);

            // iText7 has built-in error recovery
            reader.setUnethicalReading(true); // Allow "unethical" reading of damaged PDFs

            pdfDoc = new PdfDocument(reader);

            Log.d("IText7Extractor", "PDF opened successfully with iText7");
            Log.d("IText7Extractor", "Pages: " + pdfDoc.getNumberOfPages());

            // Extract images first using Android directory structure (only if bookId provided)
            List<ImageInfo> images = new ArrayList<>();
            if (bookId != null) {
                images = extractImages(context, pdfDoc, bookId);
                Log.d("IText7Extractor", "Extracted " + images.size() + " images");
            } else {
                Log.d("IText7Extractor", "Skipping image extraction (no bookId provided)");
            }

            // Extract text with image markers
            String result = extractTextWithImageMarkers(pdfDoc, images);

            Log.d("IText7Extractor", "iText7 extraction completed successfully");
            return result;

        } catch (Exception e) {
            Log.e("IText7Extractor", "iText7 extraction failed: " + e.getMessage());
            throw new IOException("iText7 también falló en procesar este PDF: " + e.getMessage());
        } finally {
            if (pdfDoc != null) {
                try {
                    pdfDoc.close();
                } catch (Exception e) {
                    Log.w("IText7Extractor", "Error closing document: " + e.getMessage());
                }
            }
            if (inputStream != null) {
                try {
                    inputStream.close();
                } catch (Exception e) {
                    Log.w("IText7Extractor", "Error closing input stream: " + e.getMessage());
                }
            }
        }
    }

    @Override
    public boolean supportsExtension(String extension) {
        return "pdf".equalsIgnoreCase(extension);
    }

    @Override
    public String[] getSupportedMimeTypes() {
        return new String[]{"application/pdf"};
    }

    /**
     * Extract images from PDF and save them to Android directory structure
     */
    private List<ImageInfo> extractImages(Context context, PdfDocument document, String bookId) {
        List<ImageInfo> images = new ArrayList<>();

        try {
            // Get book directory using provided bookId
            File bookDir = new File(context.getFilesDir(), "books/" + bookId);
            File imagesDir = new File(bookDir, "images");

            DebugLogger.d("IText7Extractor", "=== IMAGE EXTRACTION START ===");
            DebugLogger.d("IText7Extractor", "Book ID (provided): " + bookId);
            DebugLogger.d("IText7Extractor", "Book dir: " + bookDir.getAbsolutePath());
            DebugLogger.d("IText7Extractor", "Images dir: " + imagesDir.getAbsolutePath());

            if (!imagesDir.exists()) {
                boolean created = imagesDir.mkdirs();
                DebugLogger.d("IText7Extractor", "Created images dir: " + created);
                Log.d("IText7Extractor", "Created images directory: " + created);
            } else {
                DebugLogger.d("IText7Extractor", "Images dir already exists");
            }

            Log.d("IText7Extractor", "Starting image extraction. Book ID: " + bookId);
            Log.d("IText7Extractor", "Images directory: " + imagesDir.getAbsolutePath());

            int totalPages = document.getNumberOfPages();
            int maxPagesToProcess = Math.min(50, totalPages); // Limit for performance

            for (int pageNum = 1; pageNum <= maxPagesToProcess; pageNum++) {
                try {
                    PdfPage page = document.getPage(pageNum);
                    if (page == null) {
                        Log.w("IText7Extractor", "Skipping null page " + pageNum);
                        continue;
                    }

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

                                            // Generate unique hash for image - compatible with PDFBox format
                                            String imageHash = generateImageHash(name.getValue() + "_page" + pageNum);
                                            String fileName = imageHash + ".jpg";

                                            File imageFile = new File(imagesDir, fileName);

                                            // Save image if not already exists
                                            if (!imageFile.exists()) {
                                                Log.d("IText7Extractor", "Saving new image: " + fileName + " from page " + pageNum);
                                                saveImage(imageXObject, imageFile);
                                            } else {
                                                Log.d("IText7Extractor", "Image already exists: " + fileName);
                                            }

                                            // Only add if image was successfully processed
                                            if (imageFile.exists() && imageFile.length() > 0) {
                                                images.add(new ImageInfo(imageHash, fileName, pageNum));
                                                Log.d("IText7Extractor", "Successfully processed image: " + imageHash +
                                                      " (" + imageFile.length() + " bytes) from page " + pageNum);
                                            } else {
                                                Log.w("IText7Extractor", "Image file missing or empty: " + fileName);
                                            }

                                        } catch (Exception e) {
                                            Log.w("IText7Extractor", "Failed to process image on page " + pageNum + ": " + e.getMessage());
                                        }
                                    }
                                }
                            } catch (Exception e) {
                                Log.w("IText7Extractor", "Failed to get XObject on page " + pageNum + ": " + e.getMessage());
                            }
                        }
                    }
                } catch (Exception e) {
                    Log.w("IText7Extractor", "Failed to process page " + pageNum + ": " + e.getMessage());
                }
            }
        } catch (Exception e) {
            Log.e("IText7Extractor", "Error extracting images: " + e.getMessage());
        }

        Log.d("IText7Extractor", "Image extraction completed. Total images: " + images.size());
        return images;
    }

    /**
     * Extract text and insert image markers in proper app format (paragraph per line with [BREAK])
     */
    private String extractTextWithImageMarkers(PdfDocument document, List<ImageInfo> images) throws IOException {
        // Group images by page
        Map<Integer, List<ImageInfo>> imagesByPage = new HashMap<>();
        for (ImageInfo img : images) {
            imagesByPage.computeIfAbsent(img.pageNumber, k -> new ArrayList<>()).add(img);
        }

        List<String> paragraphs = new ArrayList<>();
        int totalPages = document.getNumberOfPages();
        int maxPagesToProcess = Math.min(100, totalPages);

        for (int i = 1; i <= maxPagesToProcess; i++) {
            try {
                // Extract text from page
                String pageText = "";
                try {
                    pageText = PdfTextExtractor.getTextFromPage(
                        document.getPage(i),
                        new LocationTextExtractionStrategy()
                    );
                } catch (Exception e) {
                    Log.w("IText7Extractor", "Failed to extract text from page " + i + ": " + e.getMessage());
                }

                // Get images for this page
                List<ImageInfo> pageImages = imagesByPage.get(i);

                // Insert image markers first (if any)
                if (pageImages != null && !pageImages.isEmpty()) {
                    for (ImageInfo img : pageImages) {
                        paragraphs.add("[IMG:" + img.hash + ":Imagen de la página " + i + "]");
                    }
                }

                // Process text content paragraph by paragraph
                if (pageText != null && !pageText.trim().isEmpty()) {
                    // Split text into paragraphs and clean them
                    String[] textParagraphs = pageText.split("\\n\\s*\\n|\\r\\n\\s*\\r\\n");

                    for (String para : textParagraphs) {
                        String cleanPara = para.trim().replaceAll("\\s+", " ");
                        if (!cleanPara.isEmpty() && cleanPara.length() > 2) {
                            paragraphs.add(cleanPara);
                        }
                    }

                    Log.d("IText7Extractor", "Page " + i + ": " + pageText.trim().length() + " characters");
                }

            } catch (Exception e) {
                Log.w("IText7Extractor", "Failed to process page " + i + ": " + e.getMessage());
            }
        }

        // Convert to proper app format: paragraphs separated by double line breaks (required by SentenceSegmenter)
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < paragraphs.size(); i++) {
            result.append(paragraphs.get(i));
            if (i < paragraphs.size() - 1) {
                result.append("\n\n"); // Double line break required by SentenceSegmenter
            }
        }

        return result.toString();
    }

    /**
     * Save image to file - handles /Indexed color space by manually decoding
     */
    private void saveImage(PdfImageXObject image, File outputFile) {
        FileOutputStream fos = null;
        ByteArrayOutputStream jpegStream = null;

        try {
            Log.d("IText7Extractor", "saveImage() called for: " + outputFile.getAbsolutePath());
            DebugLogger.d("IText7Extractor", "Attempting to save image: " + outputFile.getName());

            // Ensure parent directory exists
            File parentDir = outputFile.getParentFile();
            if (parentDir != null && !parentDir.exists()) {
                boolean created = parentDir.mkdirs();
                Log.d("IText7Extractor", "Created parent dir: " + created);
            }

            // Get image properties
            int width = (int) image.getWidth();
            int height = (int) image.getHeight();
            Log.d("IText7Extractor", "Image dimensions: " + width + "x" + height);

            // Method 1: Try getImageBytes(true) with decoding
            try {
                byte[] imageBytes = image.getImageBytes(true); // Apply filters and decode

                if (imageBytes != null && imageBytes.length > 0) {
                    Log.d("IText7Extractor", "Got decoded bytes: " + imageBytes.length);
                    DebugLogger.d("IText7Extractor", "Got decoded bytes: " + imageBytes.length);

                    // Try to decode as standard image format (JPEG/PNG)
                    Bitmap bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.length);

                    if (bitmap != null) {
                        Log.d("IText7Extractor", "Successfully decoded to Bitmap");
                        DebugLogger.d("IText7Extractor", "Successfully decoded to Bitmap");

                        // Save as JPEG
                        jpegStream = new ByteArrayOutputStream();
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, jpegStream);
                        byte[] jpegBytes = jpegStream.toByteArray();

                        fos = new FileOutputStream(outputFile);
                        fos.write(jpegBytes);
                        fos.flush();

                        Log.d("IText7Extractor", "Successfully saved image: " + jpegBytes.length + " bytes");
                        DebugLogger.d("IText7Extractor", "✓ Image saved: " + outputFile.getName() + " (" + jpegBytes.length + " bytes)");

                        bitmap.recycle();
                        return; // Success!
                    } else {
                        Log.w("IText7Extractor", "BitmapFactory returned null, trying manual decode");
                        DebugLogger.d("IText7Extractor", "BitmapFactory returned null, trying manual decode");
                    }
                } else {
                    Log.w("IText7Extractor", "imageBytes is null or empty");
                    DebugLogger.d("IText7Extractor", "imageBytes is null or empty");
                }
            } catch (Exception e) {
                Log.w("IText7Extractor", "Method 1 failed: " + e.getMessage());
                DebugLogger.d("IText7Extractor", "Method 1 EXCEPTION: " + e.getClass().getName() + ": " + e.getMessage());
                e.printStackTrace();
            }

            // Method 2: Manual RGB construction from raw pixel data
            try {
                byte[] imageBytes = image.getImageBytes(true);

                if (imageBytes != null && imageBytes.length > 0) {
                    Log.d("IText7Extractor", "Trying manual RGB construction");
                    DebugLogger.d("IText7Extractor", "Trying manual RGB construction, bytes: " + imageBytes.length);

                    // Try to construct bitmap manually from raw pixel data
                    // Assume RGB (3 bytes per pixel) or RGBA (4 bytes per pixel)
                    int bytesPerPixel = imageBytes.length / (width * height);

                    Log.d("IText7Extractor", "Bytes per pixel: " + bytesPerPixel);
                    DebugLogger.d("IText7Extractor", "Bytes per pixel: " + bytesPerPixel);

                    if (bytesPerPixel == 3 || bytesPerPixel == 4 || bytesPerPixel == 1) {
                        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);

                        int[] pixels = new int[width * height];
                        int byteIndex = 0;

                        for (int i = 0; i < pixels.length && byteIndex < imageBytes.length; i++) {
                            int r, g, b;

                            if (bytesPerPixel == 1) {
                                // Grayscale or Indexed - use same value for R, G, B
                                r = g = b = imageBytes[byteIndex++] & 0xFF;
                            } else if (bytesPerPixel == 3) {
                                // RGB
                                r = imageBytes[byteIndex++] & 0xFF;
                                g = imageBytes[byteIndex++] & 0xFF;
                                b = imageBytes[byteIndex++] & 0xFF;
                            } else {
                                // RGBA
                                r = imageBytes[byteIndex++] & 0xFF;
                                g = imageBytes[byteIndex++] & 0xFF;
                                b = imageBytes[byteIndex++] & 0xFF;
                                byteIndex++; // Skip alpha
                            }

                            pixels[i] = Color.rgb(r, g, b);
                        }

                        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);

                        // Save as JPEG
                        jpegStream = new ByteArrayOutputStream();
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, jpegStream);
                        byte[] jpegBytes = jpegStream.toByteArray();

                        fos = new FileOutputStream(outputFile);
                        fos.write(jpegBytes);
                        fos.flush();

                        Log.d("IText7Extractor", "Successfully saved image (manual): " + jpegBytes.length + " bytes");
                        DebugLogger.d("IText7Extractor", "✓ Image saved (manual decode): " + outputFile.getName());

                        bitmap.recycle();
                        return; // Success!
                    } else {
                        DebugLogger.d("IText7Extractor", "Invalid bytes per pixel: " + bytesPerPixel);
                    }
                } else {
                    DebugLogger.d("IText7Extractor", "Method 2: imageBytes is null or empty");
                }
            } catch (Exception e) {
                Log.w("IText7Extractor", "Method 2 failed: " + e.getMessage());
                DebugLogger.d("IText7Extractor", "Method 2 EXCEPTION: " + e.getClass().getName() + ": " + e.getMessage());
                e.printStackTrace();
            }

            // If we got here, all methods failed
            Log.e("IText7Extractor", "Failed to save image: " + outputFile.getName());
            DebugLogger.d("IText7Extractor", "✗ Failed to save image: " + outputFile.getName());

        } catch (Exception e) {
            Log.e("IText7Extractor", "Error saving image: " + e.getMessage());
            DebugLogger.d("IText7Extractor", "ERROR saving image: " + e.getMessage());
            e.printStackTrace();

            // Clean up failed file
            if (outputFile.exists()) {
                outputFile.delete();
            }
        } finally {
            if (jpegStream != null) {
                try {
                    jpegStream.close();
                } catch (IOException e) {
                    // Ignore
                }
            }
            if (fos != null) {
                try {
                    fos.close();
                } catch (IOException e) {
                    Log.w("IText7Extractor", "Error closing stream: " + e.getMessage());
                }
            }
        }
    }

    /**
     * Generate unique hash for an image - same method as PDFBox implementation
     */
    private String generateImageHash(String imageInfo) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] hash = md.digest(imageInfo.getBytes());
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return "img_" + System.currentTimeMillis();
        }
    }
}