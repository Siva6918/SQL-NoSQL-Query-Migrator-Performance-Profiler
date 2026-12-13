package com.queryprofiler.core;

import com.queryprofiler.core.model.DatabaseEngine;

/**
 * Input parameters for profiling, analyzing, or gating a query.
 */
public record ProfileRequest(
        DatabaseEngine engine,
        String query,
        String uri,
        String user,
        String password,
        String database,
        String collection,
        String planFixtureJson,
        int timeoutSeconds,
        double maxExaminedRatio,
        double maxTimeMs,
        boolean applyIndex,
        boolean confirmApply
) {
    public static Builder builder(DatabaseEngine engine, String query) {
        return new Builder(engine, query);
    }

    public static final class Builder {
        private final DatabaseEngine engine;
        private final String query;
        private String uri;
        private String user;
        private String password;
        private String database;
        private String collection;
        private String planFixtureJson;
        private int timeoutSeconds = 10;
        private double maxExaminedRatio = 10.0;
        private double maxTimeMs = 100.0;
        private boolean applyIndex = false;
        private boolean confirmApply = false;

        private Builder(DatabaseEngine engine, String query) {
            this.engine = engine;
            this.query = query;
        }

        public Builder uri(String uri) { this.uri = uri; return this; }
        public Builder user(String user) { this.user = user; return this; }
        public Builder password(String password) { this.password = password; return this; }
        public Builder database(String database) { this.database = database; return this; }
        public Builder collection(String collection) { this.collection = collection; return this; }
        public Builder planFixtureJson(String planFixtureJson) { this.planFixtureJson = planFixtureJson; return this; }
        public Builder timeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; return this; }
        public Builder maxExaminedRatio(double maxExaminedRatio) { this.maxExaminedRatio = maxExaminedRatio; return this; }
        public Builder maxTimeMs(double maxTimeMs) { this.maxTimeMs = maxTimeMs; return this; }
        public Builder applyIndex(boolean applyIndex) { this.applyIndex = applyIndex; return this; }
        public Builder confirmApply(boolean confirmApply) { this.confirmApply = confirmApply; return this; }

        public ProfileRequest build() {
            return new ProfileRequest(
                    engine, query, uri, user, password, database, collection,
                    planFixtureJson, timeoutSeconds, maxExaminedRatio, maxTimeMs,
                    applyIndex, confirmApply
            );
        }
    }
}
