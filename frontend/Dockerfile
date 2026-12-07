FROM node:22-alpine AS build
WORKDIR /app
COPY package.json .
RUN npm install --no-audit --no-fund
COPY index.html .
COPY src src
RUN npm run build

FROM node:22-alpine
WORKDIR /app
COPY --from=build /app/dist dist
COPY demo-gateway.mjs .
USER node
CMD ["node", "demo-gateway.mjs"]
