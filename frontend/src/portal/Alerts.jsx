import React, { useEffect, useState } from "react";
import { customerRequest } from "./portalApi.js";

const channels = { EMAIL: "Email", SMS: "SMS", PUSH: "Push" };
const statuses = { SENT: "Sent", PENDING: "Pending", FAILED: "Failed" };
const dateFormat = new Intl.DateTimeFormat("en-LK", { dateStyle: "medium", timeStyle: "short" });

export default function Alerts() {
  const [rows, setRows] = useState(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(true);
  const [refresh, setRefresh] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    customerRequest("/api/alerts", { signal: controller.signal })
      .then((alerts) => {
        if (!controller.signal.aborted) setRows(alerts);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) {
          setError(failure.status >= 500 || failure.status === undefined
            ? "Alerts are temporarily unavailable. Try again in a moment."
            : failure.message);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [refresh]);

  function refreshAlerts() {
    setError("");
    setLoading(true);
    setRefresh((previous) => previous + 1);
  }

  return <section className="portal-alerts">
    <h1>Alerts</h1>
    <p>Recent simulated email, SMS, and push deliveries for your account.</p>
    <button type="button" disabled={loading} onClick={refreshAlerts}>Refresh alerts</button>
    {loading && <p role="status">Loading alerts…</p>}
    {error && <p role="alert">{error}{rows?.length > 0 && " Showing the last loaded results."}</p>}
    {!loading && !error && rows?.length === 0 && <p role="status">You have no alerts yet.</p>}
    {rows?.length > 0 && <div className="portal-alerts-table">
      <table aria-label="Recent alert deliveries">
        <thead><tr><th scope="col">Alert</th><th scope="col">Channel</th><th scope="col">Status</th><th scope="col">Received</th></tr></thead>
        <tbody>{rows.map((row) => <tr key={`${row.eventId}-${row.channel}`}>
          <td>{row.message.replaceAll("international-roaming", "International roaming")}</td>
          <td>{channels[row.channel] ?? row.channel}</td>
          <td>{statuses[row.status] ?? row.status}</td>
          <td>{row.receivedAt ? <time dateTime={row.receivedAt}>{dateFormat.format(new Date(row.receivedAt))}</time> : "—"}</td>
        </tr>)}</tbody>
      </table>
    </div>}
  </section>;
}
