package com.queryprofiler.core.profiler;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import com.queryprofiler.core.model.ExecutionPlan;
import com.queryprofiler.core.safety.SafetyGuard;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Profiles MongoDB aggregation pipelines using explain("executionStats")
 * with maxTimeMS enforced and $out/$merge stages blocked.
 */
public class MongoProfiler {

    private static final Logger log = LoggerFactory.getLogger(MongoProfiler.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public ExecutionPlan profile(
            String mongoUri,
            String databaseName,
            String collectionName,
            String pipelineJson,
            int timeoutSeconds
    ) {
        SafetyGuard.validateMongoPipelineReadOnly(pipelineJson);
        if (collectionName == null || collectionName.isBlank()) {
            throw new IllegalArgumentException("MongoDB collection name is required for live profiling.");
        }
        String masked = SafetyGuard.maskUri(mongoUri);
        log.info("Profiling MongoDB pipeline on {}.{} ({})", databaseName, collectionName, masked);

        List<Document> pipelineDocs = parsePipelineDocuments(pipelineJson);

        try (MongoClient client = MongoClients.create(mongoUri)) {
            MongoDatabase db = client.getDatabase(databaseName);
            Document aggregateCmd = new Document("aggregate", collectionName)
                    .append("pipeline", pipelineDocs)
                    .append("cursor", new Document());

            Document explainCmd = new Document("explain", aggregateCmd)
                    .append("verbosity", "executionStats")
                    .append("maxTimeMS", timeoutSeconds * 1000L);

            Document result = db.runCommand(explainCmd);
            return PlanParser.parseMongoPlan(result.toJson());
        } catch (Exception e) {
            throw new IllegalStateException("MongoDB profiling failed (" + masked + "): " + e.getMessage(), e);
        }
    }

    /**
     * Explicitly creates an index on a MongoDB collection. Must only be called when user opts in.
     */
    public void applyIndex(
            String mongoUri,
            String databaseName,
            String collectionName,
            Map<String, Object> keys,
            String indexName
    ) {
        String masked = SafetyGuard.maskUri(mongoUri);
        log.info("Applying explicit MongoDB index '{}' on {}.{} ({})",
                indexName, databaseName, collectionName, masked);

        try (MongoClient client = MongoClients.create(mongoUri)) {
            MongoDatabase db = client.getDatabase(databaseName);
            Document indexKeys = new Document(keys);
            com.mongodb.client.model.IndexOptions options = new com.mongodb.client.model.IndexOptions();
            if (indexName != null && !indexName.isBlank()) {
                options.name(indexName);
            }
            db.getCollection(collectionName).createIndex(indexKeys, options);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to apply MongoDB index (" + masked + "): " + e.getMessage(), e);
        }
    }

    private List<Document> parsePipelineDocuments(String pipelineJson) {
        try {
            List<Map<String, Object>> stages = MAPPER.readValue(pipelineJson, new TypeReference<>() {});
            List<Document> docs = new ArrayList<>(stages.size());
            for (Map<String, Object> stage : stages) {
                docs.add(new Document(stage));
            }
            return docs;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid MongoDB pipeline JSON: " + e.getMessage(), e);
        }
    }
}
