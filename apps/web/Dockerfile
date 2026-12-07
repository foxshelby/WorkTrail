# Build the frontend on the host first:
#   cd apps/web && npm run build
FROM alpine:3.19

RUN apk add --no-cache nginx
COPY nginx.conf /etc/nginx/http.d/default.conf
COPY dist/ /usr/share/nginx/html/

EXPOSE 80
CMD ["nginx", "-g", "daemon off;"]
