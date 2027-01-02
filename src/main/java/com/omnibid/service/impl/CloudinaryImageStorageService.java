package com.omnibid.service.impl;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import com.omnibid.dto.storage.StoredImage;
import com.omnibid.service.ImageStorageService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;

import java.util.Map;

@Slf4j
public class CloudinaryImageStorageService implements ImageStorageService {

    private final Cloudinary cloudinary;
    private final int readTimeoutMs;

    public CloudinaryImageStorageService(Cloudinary cloudinary) {
        this(cloudinary, 15_000);
    }

    public CloudinaryImageStorageService(Cloudinary cloudinary, int readTimeoutMs) {
        this.cloudinary = cloudinary;
        this.readTimeoutMs = Math.max(1000, readTimeoutMs);
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    @Override
    public StoredImage upload(byte[] bytes, String folder) {
        return upload(bytes, folder, null);
    }

    @Override
    public StoredImage upload(byte[] bytes, String folder, String publicId) {
        if (cloudinary == null) {
            log.error("Cloudinary chưa được cấu hình, từ chối tải ảnh lên thư mục {}", folder);
            throw new BusinessException(ErrorCode.IMAGE_UPLOAD_FAILED, "Dịch vụ lưu trữ ảnh chưa được cấu hình");
        }
        if (bytes == null || bytes.length == 0) {
            throw new BusinessException(ErrorCode.INVALID_IMAGE, "Tệp ảnh không được để trống");
        }

        try {
            java.util.Map<String, Object> options = new java.util.HashMap<>();
            options.put("resource_type", "image");
            options.put("timeout", readTimeoutMs);
            if (StringUtils.hasText(folder)) {
                options.put("folder", folder);
            }
            if (StringUtils.hasText(publicId)) {
                options.put("public_id", publicId);
            }

            Map<?, ?> result = cloudinary.uploader().upload(bytes, options);
            String url = result != null ? (String) result.get("secure_url") : null;
            String returnedPublicId = result != null ? (String) result.get("public_id") : null;
            Integer width = result != null && result.get("width") instanceof Number n ? n.intValue() : null;
            Integer height = result != null && result.get("height") instanceof Number n ? n.intValue() : null;

            if (!StringUtils.hasText(url) || !StringUtils.hasText(returnedPublicId)) {
                log.error("Cloudinary trả về thiếu secure_url hoặc public_id: {}", result);
                throw new BusinessException(ErrorCode.IMAGE_UPLOAD_FAILED, "Không thể tải ảnh lên dịch vụ lưu trữ");
            }

            return new StoredImage(url, returnedPublicId, width, height);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Tải ảnh lên Cloudinary thất bại (folder={}): {}", folder, ex.getMessage(), ex);
            throw new BusinessException(ErrorCode.IMAGE_UPLOAD_FAILED, "Không thể tải ảnh lên dịch vụ lưu trữ");
        }
    }

    @Override
    public void delete(String publicId) {
        if (!StringUtils.hasText(publicId)) {
            return;
        }
        if (cloudinary == null) {
            log.warn("Bỏ qua xóa ảnh {} vì Cloudinary chưa được cấu hình", publicId);
            return;
        }
        try {
            cloudinary.uploader().destroy(publicId, ObjectUtils.asMap("resource_type", "image"));
        } catch (Exception ex) {
            log.warn("Xóa ảnh trên Cloudinary thất bại (publicId={}): {}", publicId, ex.getMessage());
        }
    }
}
