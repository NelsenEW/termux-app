import { randomBytes, timingSafeEqual } from "node:crypto";
import http from "node:http";
import type { ExtensionTabs, TabRequest } from "./tabs";

export async function startTabsBridge(tabs: ExtensionTabs) {
  const token = randomBytes(32).toString("hex");
  const expected = Buffer.from(`Bearer ${token}`);
  const server = http.createServer((request, response) => {
    const received = Buffer.from(request.headers.authorization ?? "");
    if (received.length !== expected.length || !timingSafeEqual(received, expected)) {
      response.writeHead(403).end();
      return;
    }
    if (request.method !== "POST" || request.url !== "/tabs") {
      response.writeHead(404).end();
      return;
    }
    let body = "";
    request.setEncoding("utf8");
    request.on("data", (chunk: string) => {
      body += chunk;
      if (body.length > 65536) request.destroy();
    });
    request.on("error", () => {});
    request.on("end", () => {
      void (async () => {
        try {
          const data = await tabs.dispatch(JSON.parse(body) as TabRequest);
          response.writeHead(200, { "Content-Type": "application/json" }).end(JSON.stringify({ ok: true, data }));
        } catch (error) {
          response.writeHead(200, { "Content-Type": "application/json" }).end(JSON.stringify({
            ok: false,
            error: error instanceof Error ? error.message : String(error),
          }));
        }
      })();
    });
  });
  server.requestTimeout = 5000;
  server.headersTimeout = 5000;
  await new Promise<void>((resolve, reject) => {
    server.once("error", reject);
    server.listen(0, "127.0.0.1", resolve);
  });
  server.unref();
  const address = server.address();
  if (!address || typeof address === "string") throw new Error("Extension bridge did not receive a port");
  return {
    url: `http://127.0.0.1:${address.port}/tabs`,
    token,
    close: () => { server.closeAllConnections(); server.close(); },
  };
}
