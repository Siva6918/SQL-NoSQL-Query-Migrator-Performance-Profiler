package com.queryprofiler.web;

import java.util.List;

/**
 * Curated demo samples for PostgreSQL, MySQL, and MongoDB with realistic EXPLAIN fixtures.
 */
public final class SampleCatalog {

    public record SampleQuery(
            String id,
            String title,
            String engine,
            String query,
            String planJson,
            String description
    ) {
    }

    private SampleCatalog() {
    }

    public static List<SampleQuery> samples() {
        return List.of(
                new SampleQuery(
                        "pg-seq-scan",
                        "PostgreSQL: Unindexed Orders Dashboard Query (Seq Scan)",
                        "POSTGRES",
                        "SELECT id, customer_id, total_amount, created_at FROM orders WHERE customer_id = 42 AND status = 'PAID' AND total_amount > 100 ORDER BY created_at DESC LIMIT 20",
                        """
                        [
                          {
                            "Plan": {
                              "Node Type": "Limit",
                              "Actual Rows": 20,
                              "Total Cost": 2845.12,
                              "Plans": [
                                {
                                  "Node Type": "Sort",
                                  "Actual Rows": 20,
                                  "Total Cost": 2840.00,
                                  "Plans": [
                                    {
                                      "Node Type": "Seq Scan",
                                      "Relation Name": "orders",
                                      "Filter": "((customer_id = 42) AND (status = 'PAID') AND (total_amount > 100))",
                                      "Actual Rows": 85,
                                      "Rows Removed by Filter": 99915,
                                      "Actual Loops": 1,
                                      "Total Cost": 2810.50,
                                      "Actual Total Time": 148.62
                                    }
                                  ]
                                }
                              ]
                            },
                            "Planning Time": 0.45,
                            "Execution Time": 152.34
                          }
                        ]
                        """,
                        "Full sequential scan over 100k rows with an in-memory Sort."
                ),
                new SampleQuery(
                        "pg-non-sargable",
                        "PostgreSQL: Non-Sargable LOWER(email) + Leading Wildcard",
                        "POSTGRES",
                        "SELECT id, email, plan_tier FROM users WHERE LOWER(email) = 'alice@example.com' AND company_name LIKE '%labs'",
                        """
                        [
                          {
                            "Plan": {
                              "Node Type": "Seq Scan",
                              "Relation Name": "users",
                              "Filter": "(lower(email) = 'alice@example.com' AND company_name ~~ '%labs')",
                              "Actual Rows": 1,
                              "Rows Removed by Filter": 49999,
                              "Actual Loops": 1,
                              "Total Cost": 1420.00,
                              "Actual Total Time": 68.40
                            },
                            "Planning Time": 0.25,
                            "Execution Time": 68.95
                          }
                        ]
                        """,
                        "LOWER(email) and leading wildcard LIKE '%labs' defeat standard B-Tree indexes."
                ),
                new SampleQuery(
                        "pg-indexed-pass",
                        "PostgreSQL: Indexed Orders Query (CI Gate Pass)",
                        "POSTGRES",
                        "SELECT id, customer_id, total_amount, created_at FROM orders WHERE customer_id = 42 AND status = 'PAID' ORDER BY created_at DESC LIMIT 20",
                        """
                        [
                          {
                            "Plan": {
                              "Node Type": "Index Scan",
                              "Relation Name": "orders",
                              "Index Name": "idx_orders_customer_id_status_created_at",
                              "Actual Rows": 20,
                              "Rows Removed by Filter": 0,
                              "Actual Loops": 1,
                              "Total Cost": 12.40,
                              "Actual Total Time": 0.42
                            },
                            "Planning Time": 0.18,
                            "Execution Time": 0.65
                          }
                        ]
                        """,
                        "Uses composite ESR index; zero full scans and sub-millisecond execution."
                ),
                new SampleQuery(
                        "mysql-full-scan",
                        "MySQL: Unindexed Events Query (ALL + Filesort)",
                        "MYSQL",
                        "SELECT id, org_id, event_type, created_at FROM events WHERE org_id = 105 AND event_type = 'PURCHASE' AND YEAR(created_at) = 2025 ORDER BY created_at DESC",
                        """
                        {
                          "query_block": {
                            "select_id": 1,
                            "cost_info": { "query_cost": "10450.25" },
                            "ordering_operation": {
                              "using_filesort": true,
                              "table": {
                                "table_name": "events",
                                "access_type": "ALL",
                                "rows_examined_per_scan": 100000,
                                "rows_produced_per_join": 120,
                                "filtered": "0.12",
                                "cost_info": { "read_cost": "10200.00" },
                                "attached_condition": "((org_id = 105) and (event_type = 'PURCHASE') and (year(created_at) = 2025))"
                              }
                            }
                          }
                        }
                        """,
                        "Full table scan (access_type=ALL), filesort, and non-sargable YEAR(created_at)."
                ),
                new SampleQuery(
                        "mongo-collscan",
                        "MongoDB: Unindexed Aggregation Pipeline (COLLSCAN)",
                        "MONGODB",
                        """
                        [
                          { "$match": { "tenantId": "acme-corp", "status": "ACTIVE", "amount": { "$gte": 250 } } },
                          { "$sort": { "createdAt": -1 } },
                          { "$limit": 25 }
                        ]
                        """,
                        """
                        {
                          "executionStats": {
                            "executionTimeMillis": 134,
                            "totalDocsExamined": 100000,
                            "nReturned": 25,
                            "executionStages": {
                              "stage": "SORT",
                              "nReturned": 25,
                              "inputStage": {
                                "stage": "COLLSCAN",
                                "ns": "queryprofiler.transactions",
                                "docsExamined": 100000,
                                "nReturned": 412,
                                "executionTimeMillisEstimate": 118
                              }
                            }
                          }
                        }
                        """,
                        "Collection scan (COLLSCAN) examining 100,000 docs + in-memory SORT."
                )
        );
    }
}
