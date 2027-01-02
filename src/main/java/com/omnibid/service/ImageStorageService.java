package com.omnibid.service;

import com.omnibid.dto.storage.StoredImage;

public interface ImageStorageService {

    StoredImage upload(byte[] bytes, String folder);

    default StoredImage upload(byte[] bytes, String folder, String publicId) {
        return upload(bytes, folder);
    }

    void delete(String publicId);
}
