{{/*
Expand the name of the chart.
*/}}
{{- define "communication-server.chart" -}}
{{- printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" }}
{{- end }}

{{- define "communication-server.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/*
Common labels
*/}}
{{- define "communication-server.labels" -}}
helm.sh/chart: {{ include "communication-server.chart" . }}
{{ include "communication-server.selectorLabels" . }}
{{- if .Chart.AppVersion }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
{{- end }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end }}

{{/*
Selector labels
*/}}
{{- define "communication-server.selectorLabels" -}}
{{- toYaml .Values.selectorLabels }}
app.kubernetes.io/name: {{ include "communication-server.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
{{- end }}
