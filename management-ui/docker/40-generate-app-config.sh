#!/bin/sh
set -eu

envsubst '${IDP_BASE_URL} ${CLIENT_APPLICATION_ID} ${REDIRECT_URI} ${API_BASE_URL} ${COMMUNICATION_BASE_URL}' \
    < /etc/nginx/app-config/config.json.template \
    > /usr/share/nginx/html/config.json
