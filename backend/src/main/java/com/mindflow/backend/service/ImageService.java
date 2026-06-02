package com.mindflow.backend.service;

import com.mindflow.backend.dto.response.ImageResponse;
import org.springframework.web.multipart.MultipartFile;
import java.util.List;

public interface ImageService {
    ImageResponse upload(MultipartFile file, Long noteId, Long userId);
    void delete(Long imageId, Long userId);
    ImageResponse getById(Long imageId, Long userId);
    List<ImageResponse> getByNoteId(Long noteId, Long userId);
    List<ImageResponse> getByUserId(Long userId);
}
