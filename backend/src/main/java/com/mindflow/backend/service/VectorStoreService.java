package com.mindflow.backend.service;

import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class VectorStoreService {

    private final VectorStore vectorStore;
    private final JdbcTemplate pgJdbcTemplate;

    public List<Document>similaritySearch(Long userId, String query, int topK) {
        return vectorStore.similaritySearch(
                SearchRequest.query(query)
                        .withTopK(topK)
                        .withSimilarityThreshold(0.4)
                        .withFilterExpression("userId == '" + userId + "'")
        );
    }

    public void save(List<Document> documents) {
        vectorStore.add(documents);
    }

    public void deleteByNoteId(Long noteId) {
        pgJdbcTemplate.update(
                "DELETE FROM vector_store WHERE metadata->>'noteId' = ?",
                String.valueOf(noteId)
        );
    }
}