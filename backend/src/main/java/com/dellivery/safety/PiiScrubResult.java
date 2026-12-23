package com.dellivery.safety;

import java.util.List;

public record PiiScrubResult(
        String sanitizedText,
        boolean redacted,
        List<String> categories
) {
    public String categoriesCsv() {
        return categories.isEmpty() ? "" : String.join(",", categories);
    }
}
