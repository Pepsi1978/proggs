# Bau aus dem Ordner cad-skill: docker build -f server/Dockerfile .
FROM node:24-alpine
WORKDIR /app
COPY package.json ./
COPY seite ./seite
COPY scripts ./scripts
COPY server/server.mjs ./server/server.mjs
RUN mkdir /data && chown node /data
USER node
CMD ["node", "server/server.mjs"]
