#!/bin/sh
# Chạy một lần (container es-setup): tạo ILM (xóa log sau 7 ngày) và index template cho hospital-logs-*.
# Phải chạy TRƯỚC khi Fluent Bit ghi log để mapping keyword (service/level/correlationId) có hiệu lực.
set -eu
ES="${ES_URL:-http://elasticsearch:9200}"

until curl -fsS "${ES}/_cluster/health" >/dev/null 2>&1; do
  echo "Chờ Elasticsearch..."
  sleep 3
done

curl -fsS -X PUT "${ES}/_ilm/policy/hospital-logs-7d" -H 'Content-Type: application/json' -d '{
  "policy": {
    "phases": {
      "hot": { "actions": {} },
      "delete": { "min_age": "7d", "actions": { "delete": {} } }
    }
  }
}'
echo

curl -fsS -X PUT "${ES}/_index_template/hospital-logs" -H 'Content-Type: application/json' -d '{
  "index_patterns": ["hospital-logs-*"],
  "priority": 200,
  "template": {
    "settings": {
      "number_of_shards": 1,
      "number_of_replicas": 0,
      "index.lifecycle.name": "hospital-logs-7d"
    },
    "mappings": {
      "dynamic": true,
      "properties": {
        "@timestamp":    { "type": "date" },
        "timestamp":     { "type": "keyword" },
        "service":       { "type": "keyword" },
        "level":         { "type": "keyword" },
        "correlationId": { "type": "keyword" },
        "logger":        { "type": "keyword" },
        "thread":        { "type": "keyword" },
        "environment":   { "type": "keyword" },
        "stream":        { "type": "keyword" },
        "message":       { "type": "text" },
        "stack_trace":   { "type": "text" }
      }
    }
  }
}'
echo
echo "Elasticsearch setup hoàn tất."
