{{/* Labels shared by every resource. */}}
{{- define "bm.labels" -}}
app.kubernetes.io/part-of: booksmanagement
app.kubernetes.io/instance: {{ .Release.Name }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
helm.sh/chart: {{ printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" }}
{{- end }}

{{/* metadata name + labels of a component. Call with (dict "ctx" $ "name" "kafka"). */}}
{{- define "bm.metadata" -}}
name: {{ .name }}
labels:
  app.kubernetes.io/name: {{ .name }}
  {{- include "bm.labels" .ctx | nindent 2 }}
{{- end }}

{{/* Pod selector of a component (also used by the NetworkPolicies). */}}
{{- define "bm.selector" -}}
app.kubernetes.io/name: {{ . }}
app.kubernetes.io/part-of: booksmanagement
{{- end }}

{{/* Pod template metadata. Call with (dict "ctx" $ "name" "..." "image" "..." "checksum" "..."). */}}
{{- define "bm.podMetadata" -}}
labels:
  {{- include "bm.selector" .name | nindent 2 }}
{{- $imageId := index .ctx.Values.imageIds .image }}
{{- if or $imageId .checksum }}
annotations:
  {{- with $imageId }}
  booksmanagement/image-id: {{ . | quote }}
  {{- end }}
  {{- with .checksum }}
  checksum/config: {{ . | quote }}
  {{- end }}
{{- end }}
{{- end }}

{{/*
Pod spec defaults: no Service environment variables (images like apache/kafka and debezium/connect turn every
KAFKA_* or CONNECT_* variable into a property, and Kubernetes would add KAFKA_PORT, CONNECT_SERVICE_HOST, ...) and no
API token (no pod talks to the Kubernetes API).
*/}}
{{- define "bm.podDefaults" -}}
enableServiceLinks: false
automountServiceAccountToken: false
{{- with .Values.imagePullSecrets }}
imagePullSecrets:
  {{- toYaml . | nindent 2 }}
{{- end }}
{{- end }}

{{/*
Image of a component built from this repository: bm/<name>:<tag> as given, or <images.registry>/<name>:<images.tag>
once images.registry is set (other images unchanged). Call with (dict "ctx" $ "image" "bm/author-service:1.0").
*/}}
{{- define "bm.image" -}}
{{- $registry := .ctx.Values.images.registry }}
{{- if and $registry (hasPrefix "bm/" .image) }}
{{- $ref := splitList ":" (trimPrefix "bm/" .image) }}
{{- printf "%s/%s:%s" (trimSuffix "/" $registry) (first $ref) (.ctx.Values.images.tag | default (last $ref)) }}
{{- else }}
{{- .image }}
{{- end }}
{{- end }}

{{- define "bm.keycloakIssuer" -}}
{{ .Values.publicUrls.keycloak }}/realms/booksmanagement
{{- end }}

{{/* Kafka's bootstrap address: every broker, so a client starts while one of them is down. */}}
{{- define "bm.kafkaBootstrap" -}}
{{- range $i := until (int .Values.kafka.replicas) }}{{ if $i }},{{ end }}kafka-broker-{{ $i }}.kafka-headless:9092{{ end }}
{{- end }}

{{/* NetworkPolicy peers: one podSelector per component name of the list. */}}
{{- define "bm.from" -}}
{{- range . }}
- podSelector:
    matchLabels:
      {{- include "bm.selector" . | nindent 6 }}
{{- end }}
{{- end }}

{{/* Init container that waits for a PostgreSQL Service. Call with (dict "ctx" $ "host" "author-db"). */}}
{{- define "bm.waitForDb" -}}
- name: wait-for-{{ .host }}
  image: {{ .ctx.Values.postgres.image }}
  imagePullPolicy: {{ .ctx.Values.imagePullPolicy }}
  command: ["sh", "-c", "until pg_isready -q -h {{ .host }} -p 5432; do echo waiting for {{ .host }}; sleep 2; done"]
  securityContext:
    allowPrivilegeEscalation: false
    runAsNonRoot: true
    runAsUser: 70    # postgres (alpine)
    capabilities: {drop: [ALL]}
  resources:
    requests: {cpu: 10m, memory: 16Mi}
    limits: {memory: 64Mi}
{{- end }}
