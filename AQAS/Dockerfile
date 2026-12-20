FROM eclipse-temurin:21-jre-noble

# 默认安装中文 OCR 与中文字体，用于无文字层国标 PDF 回退识别；如不需要可在构建时传 --build-arg INSTALL_OCR=false
ARG INSTALL_OCR=true

ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-Xms256m -Xmx768m"

WORKDIR /app

RUN ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo "$TZ" > /etc/timezone \
    && apt-get update \
    && if [ "$INSTALL_OCR" = "true" ]; then \
         apt-get install -y --no-install-recommends \
           tesseract-ocr \
           tesseract-ocr-chi-sim \
           fonts-wqy-zenhei \
           curl; \
       else \
         apt-get install -y --no-install-recommends curl; \
       fi \
    && rm -rf /var/lib/apt/lists/*

# 构建前先在 AQAS 目录执行：mvn -DskipTests package
COPY target/AQAS-*.jar /app/app.jar

RUN mkdir -p /app/uploads/knowledge /app/secrets

EXPOSE 8080

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
