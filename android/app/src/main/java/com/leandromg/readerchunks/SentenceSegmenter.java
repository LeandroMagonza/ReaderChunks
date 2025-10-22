package com.leandromg.readerchunks;

import java.util.ArrayList;
import java.util.List;

public class SentenceSegmenter {

    public static List<String> segmentIntoSentences(String text) {
        List<String> paragraphs = new ArrayList<>();

        if (text == null || text.trim().isEmpty()) {
            return paragraphs;
        }

        // Split by one or more line breaks (each line = separate paragraph)
        // Any number of consecutive \n should create only one paragraph break
        String[] lines = text.split("\\n+");

        for (String line : lines) {
            String cleanLine = line.trim();
            if (cleanLine.isEmpty()) {
                continue;
            }

            // Clean up multiple spaces within the line
            cleanLine = cleanLine.replaceAll("\\s+", " ");

            // Each line is a separate paragraph
            paragraphs.add(cleanLine);
        }

        return paragraphs;
    }

}