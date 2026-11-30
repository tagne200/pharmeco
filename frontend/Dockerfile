# syntax=docker/dockerfile:1.7
FROM node:24-alpine AS build
WORKDIR /app
# Certificats racine supplémentaires optionnels (proxy / antivirus qui inspecte le TLS), jamais versionnés.
COPY .build-certs/ /tmp/certs/
RUN cat /tmp/certs/*.crt > /tmp/extra-ca.pem 2>/dev/null || true
ENV NODE_EXTRA_CA_CERTS=/tmp/extra-ca.pem
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
RUN npm run build

FROM nginx:1.29-alpine
# Modèle traité au démarrage par l'image officielle (envsubst) : API_UPSTREAM = hôte:port du backend.
COPY nginx.conf.template /etc/nginx/templates/default.conf.template
ENV API_UPSTREAM=backend:8080
ENV NGINX_ENVSUBST_FILTER=API_UPSTREAM
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s CMD wget -qO- http://127.0.0.1:8080/ >/dev/null || exit 1
