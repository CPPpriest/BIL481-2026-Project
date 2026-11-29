# StudyLoft – Deployment Plan

**Team DİNÇ** · BIL481 Fall 2026 · Owner: Çınar Aktaş (C-5) · Database and environment section: Işıkalp Karakaş

## 1. Purpose and scope

This plan explains how to install, configure and run the StudyLoft server on a clean machine, and how to check that it works. StudyLoft is a Node.js/Express + Socket.io server (TypeScript) with a PostgreSQL database and a React client.

## 2. Requirements

| Item | Version | Why |
| --- | --- | --- |
| Node.js | 20.12 or newer | `scripts/db.js` reads `.env` with `process.loadEnvFile` |
| npm | comes with Node.js | installs dependencies |
| PostgreSQL | 14 or newer | stores users, items, inventory and study sessions |
| Git | any recent | gets the code |
| Browser | current Chrome, Firefox or Edge | runs the client (NFR-7) |

## 3. Get the code

```bash
git clone https://github.com/delfin-kutukcu/BIL481-2026-Project.git
cd BIL481-2026-Project/server
npm install
```

## 4. Database setup  *(owner: Işıkalp Karakaş)*

1. Create a database and a user in PostgreSQL:
   ```sql
   CREATE USER studyloft WITH PASSWORD 'choose-a-password';
   CREATE DATABASE studyloft OWNER studyloft;
   ```
2. Copy the example environment file and edit it (section 5):
   ```bash
   cp .env.example .env
   ```
3. Create the tables and add the store items:
   ```bash
   npm run db:init     # creates tables from src/db/schema.sql (existing tables are kept)
   npm run db:seed     # adds or updates store items from src/db/seed.sql
   ```
   `npm run db:reset` deletes all tables and data and builds them again. It is for development only and is refused when `NODE_ENV=production`.
4. Check: the last line of the command prints `Done. The store has N items.`

## 5. Environment variables  *(owner: Işıkalp Karakaş)*

Put them in `server/.env`. This file is ignored by Git, so passwords are never committed.

| Variable | Example | Meaning |
| --- | --- | --- |
| `DATABASE_URL` | `postgres://studyloft:change-me@localhost:5432/studyloft` | PostgreSQL connection. Special characters in the password must be URL-encoded (`@` → `%40`). |
| `JWT_SECRET` | a long random string | signs login tokens. Required; the server must not start without it. |
| `PORT` | `3000` | port of the HTTP and Socket.io server |
| `NODE_ENV` | `development` or `production` | `production` blocks `db:reset` |

## 6. Run the server

```bash
npm test            # all unit tests must pass first
npm run build       # compiles TypeScript to dist/
npm start           # starts server on PORT
```

For development, `npm run dev` restarts the server on file changes (if the script exists in `package.json`).

## 7. Verify the deployment

| Step | Command or action | Expected result |
| --- | --- | --- |
| 1 | `npm test` | all test suites pass |
| 2 | `npm run db:init` | `Done. The store has N items.` |
| 3 | `npm start` | log says the server listens on `PORT`, no error |
| 4 | open the client in the browser, register and log in | login succeeds, library screen opens |
| 5 | open a second browser tab with another user | both avatars are visible in the library |
| 6 | start a study session | the avatar shows the studying state |

## 8. Troubleshooting

| Problem | Likely cause | Fix |
| --- | --- | --- |
| `DATABASE_URL is not set` | no `.env` file | copy `.env.example` to `.env` and fill it in |
| `Reading .env needs Node.js 20.12 or newer` | old Node.js | update Node.js or set `DATABASE_URL` in the shell |
| `password authentication failed` | wrong user or password | check section 4 step 1 and `DATABASE_URL` |
| `ECONNREFUSED 5432` | PostgreSQL not running | start the PostgreSQL service |
| Port already in use | another program uses `PORT` | change `PORT` in `.env` |
| Login fails with a token error | `JWT_SECRET` missing | set it in `.env` and restart |

## 9. Updating and rollback

1. `git pull` on `main`, then `npm install`.
2. If the schema changed, run `npm run db:init` (existing tables are kept). In development you may use `db:reset`.
3. Restart the server.
4. If the new version fails, go back with `git checkout <last-good-commit>`, run `npm install`, restart. Take a database backup (`pg_dump studyloft > backup.sql`) before schema changes.

## 10. Security notes

- `.env` is never committed.
- Passwords are stored as bcrypt hashes; tokens are signed with `JWT_SECRET`.
- Use a strong `JWT_SECRET` and a non-default database password outside development.
