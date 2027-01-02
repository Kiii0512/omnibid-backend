package com.omnibid.dto.storage;

public record StoredImage(
        String url,
        String publicId,
        Integer width,
        Integer height
) {
    public StoredImage(String url, String publicId) {
        this(url, publicId, null, null);
    }
}
