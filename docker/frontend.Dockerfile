FROM node:24-bookworm-slim
ARG APP_DIR
WORKDIR /app
COPY ["${APP_DIR}/package.json", "${APP_DIR}/package-lock.json", "./"]
RUN --mount=type=cache,target=/root/.npm npm ci
COPY ["${APP_DIR}/index.html", "${APP_DIR}/*.config.*", "./"]
COPY ["${APP_DIR}/public/", "./public/"]
COPY ["${APP_DIR}/src/", "./src/"]
CMD ["npm", "run", "dev"]
