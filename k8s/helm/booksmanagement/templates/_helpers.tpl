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
{{- if or $imageId .checksum .ctx.Values.mesh.enabled }}
annotations:
  {{- with $imageId }}
  booksmanagement/image-id: {{ . | quote }}
  {{- end }}
  {{- with .checksum }}
  checksum/config: {{ . | quote }}
  {{- end }}
  {{- if .ctx.Values.mesh.enabled }}
  # rolls the pods when the mesh is switched on or off: open connections would stay as they are
  booksmanagement/mesh: ambient
  {{- end }}
{{- end }}
{{- end }}

{{/*
Pod spec defaults: no Service environment variables (images like apache/kafka and debezium/connect turn every
KAFKA_* or CONNECT_* variable into a property, and Kubernetes would add KAFKA_PORT, CONNECT_SERVICE_HOST, ...) and no
API token (no pod talks to the Kubernetes API, except those of kubernetes-monitoring.yaml, which switch it on).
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

{{/*
Name of the Secret (username, password) for a database of postgres.databases: its own login or the superuser. Fails for
an unknown database. Call with (dict "ctx" $ "database" "author_db").
*/}}
{{- define "bm.dbSecret" -}}
{{- if not (hasKey .ctx.Values.postgres.databases .database) }}{{ fail (printf "postgres.databases has no %s" .database) }}{{ end }}
{{- $db := index .ctx.Values.postgres.databases .database | default dict }}
{{- if $db.username }}postgres-{{ .database | replace "_" "-" }}{{ else }}postgres{{ end }}
{{- end }}

{{/* Environment variable of the postgres container with the password of a database's own login. */}}
{{- define "bm.dbPasswordVar" -}}
{{ . | upper | replace "-" "_" }}_DB_PASSWORD
{{- end }}

{{/* Init container that waits for PostgreSQL (its Service has no endpoint before the databases exist). */}}
{{- define "bm.waitForDb" -}}
- name: wait-for-postgres
  image: {{ .Values.postgres.image }}
  imagePullPolicy: {{ .Values.imagePullPolicy }}
  command: ["sh", "-c", "until pg_isready -q -h postgres -p 5432; do echo waiting for postgres; sleep 2; done"]
  securityContext:
    allowPrivilegeEscalation: false
    runAsNonRoot: true
    runAsUser: 70    # postgres (alpine)
    capabilities: {drop: [ALL]}
  resources:
    requests: {cpu: 10m, memory: 16Mi}
    limits: {memory: 64Mi}
{{- end }}

{{- /*
Gateway API. The API server's defaults (group, kind, weight) are written out: Argo CD would otherwise show the routes as
out of sync.
*/}}
{{- /* Attaches an HTTPRoute to Traefik's Gateway (gateway.*). Context: the root */}}
{{- define "bm.parentRefs" -}}
parentRefs:
  - group: gateway.networking.k8s.io
    kind: Gateway
    name: {{ .Values.gateway.name }}
    namespace: {{ .Values.gateway.namespace }}
    sectionName: {{ .Values.gateway.listener }}
{{- end }}

{{- /* The Service (name, port) a rule of an HTTPRoute sends to */}}
{{- define "bm.backendRefs" -}}
backendRefs:
  - {group: "", kind: Service, name: {{ .name }}, port: {{ .port }}, weight: 1}
{{- end }}

{{- /* An HTTPRoute (name) that sends everything on a host name (host) to one Service (service, port) */}}
{{- define "bm.hostRoute" -}}
apiVersion: gateway.networking.k8s.io/v1
kind: HTTPRoute
metadata:
  {{- include "bm.metadata" (dict "ctx" .ctx "name" .name) | nindent 2 }}
spec:
  {{- include "bm.parentRefs" .ctx | nindent 2 }}
  hostnames: [{{ .host | quote }}]
  rules:
    - matches:
        - path: {type: PathPrefix, value: /}
      {{- include "bm.backendRefs" (dict "name" .service "port" .port) | nindent 6 }}
{{- end }}
