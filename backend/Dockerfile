FROM node:20-alpine
WORKDIR /app
COPY package*.json ./
RUN npm ci --omit=dev
COPY src ./src
COPY schema.sql ./schema.sql
RUN mkdir -p secure_uploads && chown -R node:node /app
USER node
EXPOSE 4000
CMD ["node", "src/server.js"]
