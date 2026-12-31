{{/*
Expand the name of the chart.
*/}}
{{- define "identity-server.chart" -}}
{{- printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" }}
{{- end }}

{{- define "identity-server.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/*
Common labels
*/}}
{{- define "identity-server.labels" -}}
helm.sh/chart: {{ include "identity-server.chart" . }}
{{ include "identity-server.selectorLabels" . }}
{{- if .Chart.AppVersion }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
{{- end }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end }}

{{/*
Selector labels
*/}}
{{- define "identity-server.selectorLabels" -}}
{{- toYaml .Values.selectorLabels }}
app.kubernetes.io/name: {{ include "identity-server.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
{{- end }}

{{/*
The Secret the tenant setup's admin password is read from: the operator's passwordSecret when named, else the
chart's own, made from adminAccount.password; empty when neither is set (the server default applies).
*/}}
{{- define "identity-server.tenantSetup.adminPasswordSecretName" -}}
{{- $adminAccount := .Values.application.tenantSetup.adminAccount }}
{{- if $adminAccount.passwordSecret.name }}
{{- $adminAccount.passwordSecret.name }}
{{- else if $adminAccount.password }}
{{- include "identity-server.name" . }}-tenant-setup-admin
{{- end }}
{{- end }}

{{- define "identity-server.tenantSetup.adminPasswordSecretKey" -}}
{{- $adminAccount := .Values.application.tenantSetup.adminAccount }}
{{- if $adminAccount.passwordSecret.name }}
{{- $adminAccount.passwordSecret.key | default "password" }}
{{- else }}
{{- print "password" }}
{{- end }}
{{- end }}
