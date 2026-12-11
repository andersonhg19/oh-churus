FROM node:20-alpine AS builder
WORKDIR /app
COPY package*.json ./
RUN npm ci --legacy-peer-deps
COPY . .
ARG EXPO_PUBLIC_API_URL=http://localhost:8820
ENV EXPO_PUBLIC_API_URL=$EXPO_PUBLIC_API_URL
RUN npx expo export --platform web
# serve.json + la Content-Security-Policy con el origen de la API (sale de
# EXPO_PUBLIC_API_URL): ver scripts/cabeceras-web.js.
RUN node scripts/cabeceras-web.js serve.json dist/serve.json

FROM node:20-alpine
# Version fija: "npm install -g serve" a secas cambiaba de version sin avisar
# entre un despliegue y otro.
RUN npm install -g serve@14.2.4
WORKDIR /app
COPY --from=builder /app/dist ./dist
# serve.json va dentro de lo servido (serve lo lee de ahi; lo escribio el
# paso de cabeceras-web.js en dist/, ya con la CSP):
#  - index.html y todo lo demas con "no-cache": tras un despliegue el celular
#    pregunta si hay version nueva en vez de pedir bundles que ya no existen
#    (pantalla en blanco);
#  - los bundles de _expo/static llevan hash en el nombre: se guardan un ano.
# Sin root: el contenedor solo sirve archivos.
USER node
EXPOSE 3000
CMD ["serve", "-s", "dist", "-l", "3000"]
