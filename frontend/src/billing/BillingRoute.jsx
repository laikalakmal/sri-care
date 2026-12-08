import React from "react";
import { BillHistory, BillDetails, PaymentReturn } from "./BillingPages.jsx";

export default function BillingRoute({ path, search, request }) {
  if (path === "/bills/return") {
    const paymentId = new URLSearchParams(search).get("paymentId");
    return <PaymentReturn request={request} paymentId={paymentId} />;
  }

  const billId = path.match(/^\/bills\/([\da-f-]{36})$/i)?.[1];
  return billId ? <BillDetails request={request} billId={billId} /> : <BillHistory request={request} />;
}
