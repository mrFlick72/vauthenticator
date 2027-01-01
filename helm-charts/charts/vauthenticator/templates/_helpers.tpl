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
The Secret holding the secret of the client app vauthenticator-communication-server: the operator's when named,
else the chart's own. Its default name is a contract with the communication-server chart, which reads it too.
*/}}
{{- define "vauthenticator.tenantSetup.communicationServerClientSecretName" -}}
{{- default "vauthenticator-communication-server-client" .Values.application.tenantSetup.communicationServer.clientSecret.name }}
{{- end }}

{{/*
Stops with what to do when `helm upgrade --reuse-values` kept the values of a chart that did not have these yet.
Every template that reads one of them includes this first: Helm promises no order between templates.
*/}}
{{- define "vauthenticator.checkValues" -}}
{{- $app := .Values.application }}
{{- $missing := list }}
{{- range $name, $value := dict "kafka" .Values.kafka "in-namespace.kafka" (index .Values "in-namespace").kafka "application.tenantSetup" $app.tenantSetup "application.browserTelemetry" $app.browserTelemetry "application.redis.passwordSecret" $app.redis.passwordSecret }}
{{- if not $value }}{{- $missing = append $missing $name }}{{- end }}
{{- end }}
{{- if $missing }}
{{- fail (printf "the values of this release are from an older chart and have no %s: upgrade with your values file (helm upgrade -f my-values.yaml) or with --reset-then-reuse-values, not with --reuse-values" (join ", " $missing)) }}
{{- end }}
{{- end }}
