-- Log filters of fluent-bit.yaml.

-- Keeps the lines of the services' containers and names their service, also for lines that aren't JSON.
--   Docker:     the logging option "tag: bm.<service>" (docker-compose.yaml), written to every line as attrs.tag
--   Kubernetes: the file name <pod>_<namespace>_<container>-<id>.log (LOG_PATH already selects the services)
-- "log" is renamed to "line": the ECS JSON has an object "log" of its own.
function select_service(tag, timestamp, record)
  local service
  if type(record.attrs) == "table" and record.attrs.tag then
    service = string.match(record.attrs.tag, "^bm%.(.+)$")
  elseif record.file then
    service = string.match(record.file, "/[^/_]+_[^/_]+_([^/_]+)%-%x+%.log$")
  end
  if not service or not record.log then
    return -1, timestamp, record
  end
  return 2, timestamp, {line = (string.gsub(record.log, "%s+$", "")), service_name = service}
end

-- The raw line plus what the Loki output sends as label and structured metadata.
function to_loki(tag, timestamp, record)
  local log = type(record.log) == "table" and record.log or {}
  return 2, timestamp, {
    line = record.line,
    service_name = record.service_name,
    level = log.level,
    trace_id = record.traceId,
    span_id = record.spanId,
    correlationId = record.correlationId,
  }
end
