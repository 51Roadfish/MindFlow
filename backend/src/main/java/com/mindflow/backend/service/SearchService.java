package com.mindflow.backend.service;

import com.mindflow.backend.domain.Image;
import com.mindflow.backend.dto.response.SearchResultResponse;
import com.mindflow.backend.repository.ImageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SearchService {

    private final VectorStoreService vectorStoreService;
    private final ImageRepository imageRepository;

    public List<SearchResultResponse> search(Long userId, String query, int topK) {
        List<Document> docs = vectorStoreService.similaritySearch(userId, query, topK);

        Map<Long, List<Document>> grouped = docs.stream()
                .collect(Collectors.groupingBy(
                        d -> Long.valueOf((String) d.getMetadata().get("noteId")),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        List<SearchResultResponse> results = new ArrayList<>();
        for (Map.Entry<Long, List<Document>> entry : grouped.entrySet()) {
            Long noteId = entry.getKey();
            List<Document> noteDocs = entry.getValue();

            String noteTitle = (String) noteDocs.get(0).getMetadata().get("noteTitle");

            String bestContent = noteDocs.get(0).getContent();
            String snippet = extractSnippet(bestContent, query);

            List<String> imageUrls = imageRepository.findByNoteId(noteId).stream()
                    .map(this::toUrl)
                    .collect(Collectors.toList());

            SearchResultResponse r = new SearchResultResponse();
            r.setNoteId(noteId);
            r.setNoteTitle(noteTitle);
            r.setSnippet(snippet);
            r.setImageUrls(imageUrls);
            results.add(r);
        }
        return results;
    }

    private String extractSnippet(String content, String keyword) {
        if (content == null || content.isBlank()) return "";
        if (keyword == null || keyword.isBlank()) {
            return content.substring(0, Math.min(200, content.length()));
        }

        String lower = content.toLowerCase();
        String kw = keyword.toLowerCase();
        int pos = lower.indexOf(kw);
        if (pos < 0) return content.substring(0, Math.min(200, content.length()));

        int start = Math.max(0, pos - 40);
        int end = Math.min(content.length(), pos + keyword.length() + 40);
        StringBuilder sb = new StringBuilder();
        if (start > 0) sb.append("...");
        sb.append(content, start, end);
        if (end < content.length()) sb.append("...");
        return sb.toString();
    }

    private String toUrl(Image img) {
        String sp = img.getStoragePath().replace("\\", "/");
        int idx = sp.indexOf("uploads/");
        return idx >= 0 ? "/" + sp.substring(idx) : "/" + sp;
    }
}
