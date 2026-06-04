package com.mindflow.backend.dto.response;

import lombok.Data;
import java.util.List;

@Data
public class SearchResultResponse {
    private Long noteId;
    private String noteTitle;
    private String snippet;
    private List<String> imageUrls;
    private double score;
}
