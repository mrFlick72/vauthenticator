{{/*
Expand the name of the chart.
*/}}
{{- define "vauthenticator.chart" -}}
{{- printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" }}
{{- end }}

{{- define "vauthenticator.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" }}
{{- end }}


{{/*
Common labels
*/}}
{{- define "vauthenticator.labels" -}}
helm.sh/chart: {{ include "vauthenticator.chart" . }}
{{ include "vauthenticator.selectorLabels" . }}
{{- if .Chart.AppVersion }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
{{- end }}
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end }}

{{/*
Selector labels
*/}}
{{- define "vauthenticator.selectorLabels" -}}
{{- toYaml .Values.selectorLabels }}
app.kubernetes.io/name: {{ include "vauthenticator.name" . }}
app.kubernetes.io/instance: {{ .Release.Name }}
{{- end }}

{{/*
The Secret the tenant setup's admin password is read from: the operator's passwordSecret when named, else the
chart's own, made from adminAccount.password; empty when neither is set (the server default applies).
*/}}
{{- define "vauthenticator.tenantSetup.adminPasswordSecretName" -}}
{{- $adminAccount := .Values.application.tenantSetup.adminAccount }}
{{- if $adminAccount.passwordSecret.name }}
{{- $adminAccount.passwordSecret.name }}
{{- else if $adminAccount.password }}
{{- include "vauthenticator.name" . }}-tenant-setup-admin
{{- end }}
{{- end }}

{{- define "vauthenticator.tenantSetup.adminPasswordSecretKey" -}}
{{- $adminAccount := .Values.application.tenantSetup.adminAccount }}
{{- if $adminAccount.passwordSecret.name }}
{{- $adminAccount.passwordSecret.key | default "password" }}
{{- else }}
{{- print "password" }}
{{- end }}
{{- end }}

{{/*
The Secret holding the secret of the client app vauthenticator-communication-server: the operator's when named,
else the chart's own. Its default name is a contract with the communication-server chart, which reads it too.
*/}}
{{- define "vauthenticator.tenantSetup.communicationServerClientSecretName" -}}
{{- default "vauthenticator-communication-server-client" .Values.application.tenantSetup.communicationServer.clientSecret.name }}
{{- end }}
