FROM nginx:1.27-alpine

ENV TZ=Asia/Shanghai

RUN rm -f /etc/nginx/conf.d/default.conf

COPY nginx.conf /etc/nginx/conf.d/default.conf
# 构建前先在 aqas-frontend 目录执行：npm run build
COPY dist/ /usr/share/nginx/html/

EXPOSE 80
