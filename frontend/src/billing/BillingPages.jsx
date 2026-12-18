import React, { useEffect, useState } from "react";
import "./billing.css";

const money = (bill) => new Intl.NumberFormat("en-LK", {
  style: "currency", currency: bill.currency
}).format(Number(bill.amount));

const cardLabels = { CREDIT: "Test credit card", DEBIT: "Test debit card" };

function Status({ value }) {
  const labels = { PAID: "Paid", UNPAID: "Unpaid", PENDING: "Pending", SUCCEEDED: "Paid",
    FAILED: "Declined", CANCELLED: "Cancelled" };
  return <span className="bill-status" data-status={value}>{labels[value] || value}</span>;
}

function Load({ resource, children }) {
  if (resource.error) return <p role="alert">{resource.error}</p>;
  if (!resource.data) return <p role="status">Loading…</p>;
  return children(resource.data);
}

function useResource(request, url, poll = false) {
  const [resource, setResource] = useState({});
  useEffect(() => {
    if (!url) return;
    let active = true;
    let timer;
    let attempts = 0;
    async function load() {
      try {
        const data = await request(url);
        if (active) {
          setResource({ data });
          if (poll && data.status === "PENDING" && ++attempts < 15) {
            timer = setTimeout(load, 1000);
          }
        }
      } catch (error) {
        if (active) setResource({ error: error.message });
      }
    }
    setResource({});
    load();
    return () => { active = false; clearTimeout(timer); };
  }, [request, url, poll]);
  return resource;
}

export function BillHistory({ request }) {
  const resource = useResource(request, "/api/bills");
  return <section className="billing">
    <h1>Billing</h1>
    <p className="muted">View and pay your Sri-Care bills.</p>
    <Load resource={resource}>{(bills) => bills.length ? <div className="table-wrap">
      <table><thead><tr><th>Billing period</th><th>Due date</th><th>Amount</th><th>Status</th><th>Details</th></tr></thead>
      <tbody>{bills.map((bill) => <tr key={bill.billId}>
        <td>{bill.period}</td><td>{bill.dueOn}</td><td>{money(bill)}</td><td><Status value={bill.status}/></td>
        <td><a href={`/bills/${bill.billId}`} aria-label={`Open bill for ${bill.period}`}>Open bill</a></td>
      </tr>)}</tbody></table>
    </div> : <p>You have no bills yet.</p>}</Load>
  </section>;
}

export function BillDetails({ request, billId }) {
  const resource = useResource(request, `/api/bills/${encodeURIComponent(billId)}`);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState("");
  async function pay() {
    setBusy(true);
    setNotice("");
    try {
      const result = await request(`/api/bills/${encodeURIComponent(billId)}/payments`, { method: "POST" });
      if (result.checkoutUrl && result.status === "PENDING") {
        window.location.assign(result.checkoutUrl);
      } else if (result.status !== "PENDING") {
        window.location.assign(`/bills/return?paymentId=${encodeURIComponent(result.paymentId)}`);
      } else {
        setNotice("Checkout is temporarily unavailable. Try again to resume the same payment.");
      }
    } catch (error) {
      setNotice(error.message);
    } finally {
      setBusy(false);
    }
  }
  return <section className="billing">
    <a href="/bills">All bills</a>
    <Load resource={resource}>{(bill) => <>
      <h1>Bill for {bill.period}</h1>
      <div className="bill-card">
        <p className="money">{money(bill)}</p>
        <Status value={bill.status}/>
        <dl><dt>Issued</dt><dd>{bill.issuedOn}</dd><dt>Due date</dt><dd>{bill.dueOn}</dd></dl>
        {bill.status === "UNPAID" && <button disabled={busy} onClick={pay}>{busy ? "Opening checkout…" : "Pay bill"}</button>}
        {notice && <p role="status">{notice}</p>}
      </div>
    </>}</Load>
  </section>;
}

export function PaymentReturn({ request, paymentId }) {
  const resource = useResource(request, paymentId && `/api/payments/${encodeURIComponent(paymentId)}`, true);
  return <section className="billing"><a href="/bills">All bills</a><h1>Payment status</h1>
    {paymentId ? <Load resource={resource}>{(payment) => <div className="bill-card">
      <div role="status">
        <Status value={payment.status}/>
        <p>{{
          SUCCEEDED: "Your bill has been paid.",
          FAILED: "The payment was declined. You can try again from the bill.",
          CANCELLED: "The payment was cancelled. You can try again from the bill.",
          PENDING: "Waiting for payment confirmation. Refresh this page to check again."
        }[payment.status]}</p>
      </div>
      <dl className="payment-details">
        {cardLabels[payment.cardType] && <><dt>Method</dt><dd>{cardLabels[payment.cardType]}</dd></>}
        <dt>Reference</dt><dd>{payment.paymentId}</dd>
      </dl>
      <a href={`/bills/${payment.billId}`}>Return to bill</a>
    </div>}</Load> : <p role="alert">The payment reference is missing.</p>}
  </section>;
}
