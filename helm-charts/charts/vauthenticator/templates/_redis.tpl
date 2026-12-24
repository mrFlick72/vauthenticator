{{/* The Secret the chart generates the in-namespace Redis's password in, when redis.auth.existingSecret still names it. */}}
{{- define "vauthenticator.redis.generatedSecretName" -}}
vauthenticator-redis
{{- end }}

{{- define "vauthenticator.redis.inNamespaceWithPassword" -}}
{{- if and (index .Values "in-namespace" "redis" "enabled") .Values.redis.auth.enabled }}true{{ end }}
{{- end }}

{{/* The Secret and key the authorization server reads the password from; empty when Redis asks for none. */}}
{{- define "vauthenticator.redis.passwordSecretName" -}}
{{- if .Values.application.redis.passwordSecret.name }}
{{- .Values.application.redis.passwordSecret.name }}
{{- else if include "vauthenticator.redis.inNamespaceWithPassword" . }}
{{- required "redis.auth.existingSecret must name the Secret with the Redis password" .Values.redis.auth.existingSecret }}
{{- end }}
{{- end }}

{{- define "vauthenticator.redis.passwordSecretKey" -}}
{{- if .Values.application.redis.passwordSecret.name }}
{{- .Values.application.redis.passwordSecret.key }}
{{- else }}
{{- .Values.redis.auth.existingSecretPasswordKey }}
{{- end }}
{{- end }}
