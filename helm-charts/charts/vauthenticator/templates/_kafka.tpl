{{/*
Kafka carries the authorization server's events to the communication server, and the identity server's events (docs/adr/0003). The names below are a contract with the communication-server and identity-server charts: they find the broker, its
CA and their passwords by them, so they do not depend on the release name.
*/}}

{{- define "vauthenticator.kafka.name" -}}
vauthenticator-kafka
{{- end }}

{{/* Defaults here too: `helm upgrade --reuse-values` keeps the values of a release from before the identity server. */}}
{{- define "vauthenticator.kafka.identityServerUsername" -}}
{{- ((.Values.kafka.users).identityServer).username | default "identityserver" }}
{{- end }}

{{- define "vauthenticator.kafka.identityEventChannel" -}}
{{- .Values.kafka.identityEventChannel | default "identity-server-events" }}
{{- end }}

{{- define "vauthenticator.kafka.usersSecretName" -}}
{{- default "vauthenticator-kafka-users" .Values.kafka.users.secretName }}
{{- end }}

{{- define "vauthenticator.kafka.tlsSecretName" -}}
{{- default "vauthenticator-kafka-tls" .Values.kafka.tls.caSecretName }}
{{- end }}

{{/*
`<name>.<namespace>.svc`, not the full `.svc.<clusterDomain>` name: with the usual `ndots:5`, a resolver tries the
full name with the search domains appended first, and an upstream DNS that answers any name (some home and
corporate resolvers do) then wins. The shorter name is completed by the first search domain. Both are in the
broker certificate.
*/}}
{{- define "vauthenticator.kafka.host" -}}
{{- printf "%s.%s.svc" (include "vauthenticator.kafka.name" .) .Release.Namespace }}
{{- end }}

{{- define "vauthenticator.kafka.bootstrapServers" -}}
{{- if .Values.kafka.bootstrapServers }}
{{- .Values.kafka.bootstrapServers }}
{{- else if include "vauthenticator.kafka.inNamespace" . }}
{{- printf "%s:9092" (include "vauthenticator.kafka.host" .) }}
{{- else }}
{{- fail "kafka.bootstrapServers must be set when in-namespace.kafka.enabled is false" }}
{{- end }}
{{- end }}

{{- define "vauthenticator.kafka.inNamespace" -}}
{{- if (index .Values "in-namespace" "kafka" "enabled") }}true{{ end }}
{{- end }}

{{/*
A generated secret value that survives `helm upgrade`: the existing Secret's value when there is one, a new
random one otherwise. `lookup` sees no cluster under `helm template` or a GitOps renderer, which then generates
new values on every render: set the values explicitly there (see charts/README.md).
*/}}
{{- define "vauthenticator.kafka.persistedValue" -}}
{{- $existing := lookup "v1" "Secret" .namespace .secret }}
{{- if and $existing $existing.data (hasKey $existing.data .key) }}
{{- index $existing.data .key }}
{{- else }}
{{- .generate | b64enc }}
{{- end }}
{{- end }}

{{/* The broker's ConfigMap; the StatefulSet restarts the broker when it changes. */}}
{{- define "vauthenticator.kafka.config" -}}
{{- $name := include "vauthenticator.kafka.name" . }}
apiVersion: v1
kind: ConfigMap
metadata:
  name: {{ $name }}-config
  namespace: {{ .Release.Namespace }}
  labels:
    {{- include "vauthenticator.labels" . | nindent 4 }}
data:
  server.properties: |
    process.roles=broker,controller
    node.id=1
    log.dirs=/var/lib/kafka/data
    # CONTROLLER and INTERNAL bind to localhost only: the node talks to itself there, as User:ANONYMOUS, which is
    # why ANONYMOUS is a super user below. Nothing outside the pod can reach those listeners.
    listeners=CLIENT://:9092,INTERNAL://127.0.0.1:9094,CONTROLLER://127.0.0.1:9093
    advertised.listeners=CLIENT://{{ include "vauthenticator.kafka.host" . }}:9092,INTERNAL://127.0.0.1:9094
    listener.security.protocol.map=CLIENT:SASL_SSL,INTERNAL:PLAINTEXT,CONTROLLER:PLAINTEXT
    inter.broker.listener.name=INTERNAL
    controller.listener.names=CONTROLLER
    controller.quorum.voters=1@127.0.0.1:9093
    sasl.enabled.mechanisms=PLAIN
    listener.name.client.sasl.enabled.mechanisms=PLAIN
    listener.name.client.ssl.client.auth=none
    ssl.keystore.type=PEM
    ssl.keystore.location=/var/run/kafka/keystore.pem
    authorizer.class.name=org.apache.kafka.metadata.authorizer.StandardAuthorizer
    super.users=User:admin;User:ANONYMOUS
    allow.everyone.if.no.acl.found=false
    # topics come only from the provisioning job, with their retention and ACLs
    auto.create.topics.enable=false
    offsets.topic.replication.factor=1
    transaction.state.log.replication.factor=1
    transaction.state.log.min.isr=1
    group.initial.rebalance.delay.ms=0
  start.sh: |
    set -eu
    # the generated key is PKCS#1; Kafka reads a PEM keystore only with a PKCS#8 key
    openssl pkcs8 -topk8 -nocrypt -in /etc/kafka-tls/tls.key -out /var/run/kafka/key.pem
    cat /var/run/kafka/key.pem /etc/kafka-tls/tls.crt > /var/run/kafka/keystore.pem
    rm /var/run/kafka/key.pem
    cp /etc/kafka-config/server.properties /var/run/kafka/server.properties
    {
      printf 'listener.name.client.plain.sasl.jaas.config=org.apache.kafka.common.security.plain.PlainLoginModule required'
      printf ' username="admin" password="%s"' "$ADMIN_PASSWORD"
      printf ' user_admin="%s"' "$ADMIN_PASSWORD"
      printf ' user_{{ .Values.kafka.users.authServer.username }}="%s"' "$AUTH_SERVER_PASSWORD"
      printf ' user_{{ .Values.kafka.users.communicationServer.username }}="%s"' "$COMMUNICATION_SERVER_PASSWORD"
      printf ' user_{{ include "vauthenticator.kafka.identityServerUsername" . }}="%s";\n' "$IDENTITY_SERVER_PASSWORD"
    } >> /var/run/kafka/server.properties
    /opt/kafka/bin/kafka-storage.sh format --ignore-formatted -t "$CLUSTER_ID" -c /var/run/kafka/server.properties
    exec /opt/kafka/bin/kafka-server-start.sh /var/run/kafka/server.properties
{{- end }}
