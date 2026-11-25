# Aulara frontend (Vite + React) — multi-stage: build the static bundle, serve with nginx.
# The SPA talks to the backend only through the gateway. By default VITE_API_BASE_URL is EMPTY, so the
# app calls /api/** on its own origin and nginx proxies that to the api-gateway Service (no CORS, and the
# same image works in docker-compose, kind and EKS). Override the build-arg to bake an absolute URL instead.

# ---- Stage 1: build ----
FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
ARG VITE_API_BASE_URL=""
ENV VITE_API_BASE_URL=$VITE_API_BASE_URL
RUN npm run build

# ---- Stage 2: serve ----
FROM nginx:1.29-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80
