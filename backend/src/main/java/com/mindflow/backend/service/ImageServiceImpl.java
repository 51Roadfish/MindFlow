package com.mindflow.backend.service;

import com.mindflow.backend.domain.Image;
import com.mindflow.backend.dto.response.ImageResponse;
import com.mindflow.backend.repository.ImageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ImageServiceImpl implements ImageService {

    private static String getUploadRoot() {
        return System.getProperty("user.dir") + "/uploads/images";
    }
    private static final Set<String> ALLOWED_TYPES = Set.of(
            "image/jpeg", "image/png", "image/gif", "image/webp"
    );
    private static final long MAX_SIZE = 10 * 1024 * 1024;

    private final ImageRepository imageRepository;

    @Override
    public ImageResponse upload(MultipartFile file, Long noteId, Long userId) {
        if (file.isEmpty()) {
            throw new RuntimeException("文件为空");
        }
        if (file.getSize() > MAX_SIZE) {
            throw new RuntimeException("文件大小不能超过 10MB");
        }
        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_TYPES.contains(contentType)) {
            throw new RuntimeException("仅支持 JPEG/PNG/GIF/WebP 格式");
        }

        try {
            String originalName = file.getOriginalFilename();
            String ext = "";
            if (originalName != null && originalName.contains(".")) {
                ext = originalName.substring(originalName.lastIndexOf("."));
            }
            String newFilename = UUID.randomUUID().toString() + ext;

            LocalDate now = java.time.LocalDate.now();
            String relativeDir = userId + "/" + now.getYear() + "/" + String.format("%02d", now.getMonthValue());
            Path uploadDir = Paths.get(getUploadRoot(), relativeDir);
            Files.createDirectories(uploadDir);

            Path filePath = uploadDir.resolve(newFilename);
            file.transferTo(filePath.toFile());

            Image image = new Image();
            image.setUserId(userId);
            image.setNoteId(noteId);
            image.setFilename(newFilename);
            image.setOriginalName(originalName);
            image.setMimeType(contentType);
            image.setFileSize(file.getSize());
            image.setStoragePath(filePath.toString().replace("\\", "/"));

            image = imageRepository.save(image);

            log.info("Image uploaded: id={}, originalName={}, userId={}", image.getId(), originalName, userId);
            return toResponse(image);

        } catch (IOException e) {
            throw new RuntimeException("文件保存失败: " + e.getMessage());
        }
    }

    @Override
    public void delete(Long imageId, Long userId) {
        Image image = imageRepository.findById(imageId)
                .orElseThrow(() -> new RuntimeException("图片不存在"));
        if (!image.getUserId().equals(userId)) {
            throw new RuntimeException("无权删除此图片");
        }
        try {
            Path filePath = Paths.get(image.getStoragePath());
            Files.deleteIfExists(filePath);
        } catch (IOException e) {
            log.warn("删除图片文件失败: {}", image.getStoragePath(), e);
        }
        imageRepository.delete(image);
        log.info("Image deleted: id={}, userId={}", imageId, userId);
    }

    @Override
    public ImageResponse getById(Long imageId, Long userId) {
        Image image = imageRepository.findById(imageId)
                .orElseThrow(() -> new RuntimeException("图片不存在"));
        if (!image.getUserId().equals(userId)) {
            throw new RuntimeException("无权访问此图片");
        }
        return toResponse(image);
    }

    @Override
    public List<ImageResponse> getByNoteId(Long noteId, Long userId) {
        return imageRepository.findByUserIdAndNoteId(userId, noteId)
                .stream().map(this::toResponse).collect(Collectors.toList());
    }

    @Override
    public List<ImageResponse> getByUserId(Long userId) {
        return imageRepository.findByUserId(userId)
                .stream().map(this::toResponse).collect(Collectors.toList());
    }

    private String toUrl(String storagePath) {
        String normalized = storagePath.replace("\\", "/");
        int idx = normalized.indexOf("uploads/");
        return idx >= 0 ? "/" + normalized.substring(idx) : "/" + normalized;
    }

    private ImageResponse toResponse(Image image) {
        ImageResponse r = new ImageResponse();
        r.setId(image.getId());
        r.setUrl(toUrl(image.getStoragePath()));
        r.setFilename(image.getFilename());
        r.setOriginalName(image.getOriginalName());
        r.setMimeType(image.getMimeType());
        r.setFileSize(image.getFileSize());
        r.setVlDescription(image.getVlDescription());
        r.setNoteId(image.getNoteId());
        r.setCreatedAt(image.getCreatedAt());
        return r;
    }
}
