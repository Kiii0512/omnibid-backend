package com.omnibid.common;

import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
public class ChatImageValidator {

    private static final int MAX_FILENAME_LENGTH = 255;

    private static final Map<String, String> EXTENSION_TO_FORMAT = Map.of(
            "jpg", "jpeg",
            "jpeg", "jpeg",
            "png", "png",
            "webp", "webp",
            "gif", "gif"
    );

    private static final Map<String, String> MIME_TO_FORMAT = Map.of(
            "image/jpeg", "jpeg",
            "image/jpg", "jpeg",
            "image/png", "png",
            "image/webp", "webp",
            "image/gif", "gif"
    );

    private static final Map<String, String> FORMAT_TO_CANONICAL_MIME = Map.of(
            "jpeg", "image/jpeg",
            "png", "image/png",
            "webp", "image/webp",
            "gif", "image/gif"
    );

    private static final Set<String> DANGEROUS_INNER_EXTENSIONS = Set.of(
            "svg", "svgz", "html", "htm", "xhtml", "xml", "js", "mjs", "cjs",
            "php", "phtml", "jsp", "jspx", "asp", "aspx", "exe", "dll", "msi",
            "bat", "cmd", "sh", "bash", "ps1", "pdf", "doc", "docx", "xls", "xlsx",
            "zip", "rar", "7z", "tar", "gz", "jar"
    );

    public record ValidatedChatImage(
            byte[] bytes,
            String sanitizedFilename,
            String contentType,
            long fileSizeBytes
    ) {}

    public ValidatedChatImage validate(MultipartFile file, long maxSizeBytes) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.CHAT_ATTACHMENT_UNSUPPORTED_TYPE, "Tệp ảnh không được để trống");
        }
        long limit = Math.max(1L, maxSizeBytes);
        if (file.getSize() > limit) {
            throw new BusinessException(ErrorCode.CHAT_ATTACHMENT_TOO_LARGE);
        }

        String sanitizedFilename = sanitizeFilename(file.getOriginalFilename());
        String extFormat = validateExtension(sanitizedFilename);
        String mimeFormat = validateContentType(file.getContentType());

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.CHAT_ATTACHMENT_UNSUPPORTED_TYPE, "Không thể đọc nội dung tệp ảnh");
        }

        if (bytes.length == 0) {
            throw new BusinessException(ErrorCode.CHAT_ATTACHMENT_UNSUPPORTED_TYPE, "Tệp ảnh không được để trống");
        }
        if (bytes.length > limit) {
            throw new BusinessException(ErrorCode.CHAT_ATTACHMENT_TOO_LARGE);
        }

        String magicFormat = detectMagicFormat(bytes);
        if (magicFormat == null || !magicFormat.equals(extFormat) || !magicFormat.equals(mimeFormat)) {
            throw new BusinessException(
                    ErrorCode.CHAT_ATTACHMENT_UNSUPPORTED_TYPE,
                    "Chỉ hỗ trợ ảnh JPG, PNG, WEBP, GIF hợp lệ (sai định dạng hoặc tệp giả mạo)"
            );
        }

        return new ValidatedChatImage(
                bytes,
                sanitizedFilename,
                FORMAT_TO_CANONICAL_MIME.get(magicFormat),
                bytes.length
        );
    }

    public String sanitizeFilename(String rawFilename) {
        if (rawFilename == null || rawFilename.isBlank()) {
            throw new BusinessException(ErrorCode.CHAT_ATTACHMENT_UNSUPPORTED_TYPE, "Tên tệp ảnh không hợp lệ");
        }
        String normalized = rawFilename.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String baseName = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        StringBuilder cleaned = new StringBuilder(baseName.length());
        for (int i = 0; i < baseName.length(); i++) {
            char ch = baseName.charAt(i);
            if (!Character.isISOControl(ch) && ch != '/' && ch != '\\') {
                cleaned.append(ch);
            }
        }
        String result = cleaned.toString().trim();
        if (result.isEmpty() || result.startsWith(".")) {
            throw new BusinessException(ErrorCode.CHAT_ATTACHMENT_UNSUPPORTED_TYPE, "Tên tệp ảnh không hợp lệ");
        }
        if (result.length() > MAX_FILENAME_LENGTH) {
            int dot = result.lastIndexOf('.');
            if (dot > 0) {
                String ext = result.substring(dot);
                int maxPrefix = Math.max(1, MAX_FILENAME_LENGTH - ext.length());
                result = result.substring(0, maxPrefix) + ext;
            } else {
                result = result.substring(0, MAX_FILENAME_LENGTH);
            }
        }
        return result;
    }

    private String validateExtension(String filename) {
        String[] parts = filename.split("\\.");
        if (parts.length < 2) {
            throw new BusinessException(ErrorCode.CHAT_ATTACHMENT_UNSUPPORTED_TYPE, "Tệp ảnh thiếu phần mở rộng hợp lệ");
        }
        String lastExt = parts[parts.length - 1].toLowerCase(Locale.ROOT);
        String format = EXTENSION_TO_FORMAT.get(lastExt);
        if (format == null) {
            throw new BusinessException(ErrorCode.CHAT_ATTACHMENT_UNSUPPORTED_TYPE);
        }
        for (int i = 1; i < parts.length - 1; i++) {
            String innerExt = parts[i].toLowerCase(Locale.ROOT);
            if (DANGEROUS_INNER_EXTENSIONS.contains(innerExt)) {
                throw new BusinessException(
                        ErrorCode.CHAT_ATTACHMENT_UNSUPPORTED_TYPE,
                        "Tên tệp chứa phần mở rộng kép không được phép"
                );
            }
        }
        return format;
    }

    private String validateContentType(String rawContentType) {
        if (rawContentType == null || rawContentType.isBlank()) {
            throw new BusinessException(ErrorCode.CHAT_ATTACHMENT_UNSUPPORTED_TYPE);
        }
        String baseMime = rawContentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
        String format = MIME_TO_FORMAT.get(baseMime);
        if (format == null) {
            throw new BusinessException(ErrorCode.CHAT_ATTACHMENT_UNSUPPORTED_TYPE);
        }
        return format;
    }

    private String detectMagicFormat(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return "jpeg";
        }
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && (bytes[1] & 0xFF) == 0x50
                && (bytes[2] & 0xFF) == 0x4E
                && (bytes[3] & 0xFF) == 0x47
                && (bytes[4] & 0xFF) == 0x0D
                && (bytes[5] & 0xFF) == 0x0A
                && (bytes[6] & 0xFF) == 0x1A
                && (bytes[7] & 0xFF) == 0x0A) {
            return "png";
        }
        if (bytes.length >= 6
                && bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8'
                && (bytes[4] == '7' || bytes[4] == '9') && bytes[5] == 'a') {
            return "gif";
        }
        if (bytes.length >= 12
                && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "webp";
        }
        return null;
    }
}
