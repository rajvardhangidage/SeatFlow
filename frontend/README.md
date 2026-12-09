# SeatFlow frontend

React + TypeScript + Vite + Tailwind. Talks only to the gateway (`/api/...`).

```bash
npm install
npm run dev      # http://localhost:5173, /api is proxied to http://localhost:8080
npm test         # Vitest
npm run build    # type-check + production build
```

Set `GATEWAY_URL` to point the dev proxy somewhere else.
