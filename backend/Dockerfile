FROM php:8.3-cli-alpine
RUN apk add --no-cache sqlite-libs curl-dev && docker-php-ext-install pdo_sqlite opcache >/dev/null 2>&1 || true
WORKDIR /app
COPY . /app
ENV PORT=8080
EXPOSE 8080
VOLUME ["/app/data"]
CMD ["sh", "start.sh"]
