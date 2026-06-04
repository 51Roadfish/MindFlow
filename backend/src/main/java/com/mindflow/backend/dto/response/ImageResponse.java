package com.mindflow.backend.dto.response;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class ImageResponse {
    private Long id;
    private String url;
    private String filename;
    private String originalName;
    private String mimeType;
    private Long fileSize;
    private String vlDescription;
    private Long noteId;
    private LocalDateTime createdAt;
}
