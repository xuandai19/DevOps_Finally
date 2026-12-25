#!/bin/sh
# Chạy một lần (container kibana-setup): tạo data view "hospital-logs-*" và đặt làm mặc định.
set -eu
KIBANA="${KIBANA_URL:-http://kibana:5601}"

until curl -fsS "${KIBANA}/api/status" 2>/dev/null | grep -q '"level":"available"'; do
  echo "Chờ Kibana..."
  sleep 5
done

curl -fsS -X POST "${KIBANA}/api/data_views/data_view" \
  -H 'kbn-xsrf: true' -H 'Content-Type: application/json' \
  -d '{"override": true, "data_view": {"id": "hospital-logs", "title": "hospital-logs-*", "name": "Hospital logs", "timeFieldName": "@timestamp"}}'
echo
curl -fsS -X POST "${KIBANA}/api/data_views/default" \
  -H 'kbn-xsrf: true' -H 'Content-Type: application/json' \
  -d '{"data_view_id": "hospital-logs", "force": true}'
echo
echo "Kibana setup hoàn tất. Mở Discover và lọc: correlationId : \"<id>\"  hoặc  service : \"appointment-service\" and level : \"ERROR\""
