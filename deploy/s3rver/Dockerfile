FROM alpine:3.19

RUN apk add --no-cache nodejs npm \
    && npm config set registry https://registry.npmmirror.com

WORKDIR /app
COPY package.json ./
RUN npm install --omit=dev --no-audit --no-fund

EXPOSE 4568
CMD ["node", "./node_modules/s3rver/bin/s3rver.js", "-d", "/data", "-a", "0.0.0.0", "-p", "4568", "--no-vhost-buckets"]
