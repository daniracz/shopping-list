FROM node:22-alpine AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
ARG APP_VERSION
ENV VITE_APP_VERSION=$APP_VERSION
RUN npm run build

FROM nginxinc/nginx-unprivileged:1.27-alpine
# The image is the same for every environment. At startup the stock entrypoint fills the template with these
# variables (envsubst replaces only the ones set here or in the container) and nginx serves them as /config.js.
# API_URL empty = the backend is on the app's own host under /api.
ENV API_URL="" \
    OIDC_AUTHORITY="" \
    OIDC_CLIENT_ID="shopping-list-web"
COPY nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /src/dist /usr/share/nginx/html
EXPOSE 8080
