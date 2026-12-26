import React, { useState } from 'react';
import { CreditCard } from 'lucide-react';
import { parentAPI } from '../../services/api';

const problem = (err) => err.response?.data?.message || 'We couldn’t do that just now. Please try again.';
const day = (value) => new Date(value).toLocaleDateString(undefined, { day: 'numeric', month: 'long', year: 'numeric' });
const money = (amount) => `₹${Number(amount).toLocaleString('en-IN')}`;

const WAYS = [
  ['TEST_UPI', 'Test UPI', 'Always goes through.'],
  ['TEST_CARD', 'Test card', 'Always goes through.'],
  ['TEST_CARD_DECLINED', 'Test card that is declined', 'Shows what happens when a payment fails.'],
  ['TEST_CARD_FAILS_LATER', 'Test card that stops working', 'Goes through today, then fails next month.'],
];
const wayName = (method) => WAYS.find(([key]) => key === method)?.[1] || 'Test payment';

/** The family plan with a simulated checkout. It never asks for card or UPI details, and no money moves. */
export default function PlanPanel({ plan, isDemo, onChange }) {
  const [paying, setPaying] = useState(false);
  const [busy, setBusy] = useState(false);
  const [note, setNote] = useState(null); // { bad, text }

  const run = async (action, describe) => {
    setBusy(true);
    setNote(null);
    try {
      const { data } = await action();
      onChange(data);
      setNote({ text: describe(data), bad: data.status === 'PAST_DUE' });
    } catch (err) {
      setNote({ bad: true, text: problem(err) });
    } finally {
      setBusy(false);
    }
  };

  const paid = (data) => {
    onChange(data);
    setPaying(false);
    setNote({ text: `Your test payment went through. The family plan runs until ${day(data.currentPeriodEnd)}.` });
  };

  const active = plan?.hasSubscription;
  const late = plan?.status === 'PAST_DUE';
  const ending = plan?.cancelAtPeriodEnd;
  const upTo = `Up to ${plan?.maxChildren || 4} children on this account.`;

  return (
    <>
      {note && <p role={note.bad ? 'alert' : 'status'} className={`pr-alert ${note.bad ? 'is-bad' : 'is-ok'}`}>{note.text}</p>}

      <section className="pr-card">
        {plan?.checkoutEnabled && <div className="pr-pills"><span className="pr-pill pr-pill-warn">Test checkout, no real money</span></div>}
        {!active && (
          <>
            <h2>Free pilot</h2>
            <p>{upTo} {plan?.checkoutEnabled
              ? `MySlate is free for now. Later the family plan would cost ${money(plan.planPrice)} a month, and you can try how paying for it will work.`
              : 'If we add a paid plan, you’ll see the price first and choose for yourself.'}</p>
          </>
        )}
        {active && (
          <>
            <h2>Family plan, {money(plan.priceAmount)} a month</h2>
            <p>{upTo} {late
              ? 'The last payment didn’t go through.'
              : ending
                ? `The plan ends on ${day(plan.currentPeriodEnd)}, and you won’t be charged again.`
                : `Renews on ${day(plan.currentPeriodEnd)} with ${wayName(plan.paymentMethod)}.`}</p>
          </>
        )}
        {!isDemo && plan?.checkoutEnabled && (
          <div className="pr-actions">
            {(!active || late) && <button type="button" className="pr-btn pr-btn-primary" disabled={busy} onClick={() => { setNote(null); setPaying(true); }}><CreditCard size={16} aria-hidden="true" /> {late ? 'Pay another way' : 'Try the family plan'}</button>}
            {active && ending && !late && <button type="button" className="pr-btn pr-btn-primary" disabled={busy} onClick={() => run(parentAPI.keepPlan, (d) => `Your plan carries on. It renews on ${day(d.currentPeriodEnd)}.`)}>Keep my plan</button>}
            {active && (!ending || late) && <button type="button" className="pr-btn pr-btn-ghost" disabled={busy} onClick={() => run(parentAPI.cancelPlan, (d) => (d.hasSubscription ? `Cancelled. You keep the plan until ${day(d.currentPeriodEnd)}.` : 'Cancelled. You’re back on the free pilot.'))}>Cancel plan</button>}
          </div>
        )}
        {!isDemo && plan?.checkoutEnabled && active && (
          <div className="pr-line">
            <span className="pr-quiet">For testing: {late ? 'see what happens if nobody pays.' : 'see what happens when this month ends.'}</span>
            <button type="button" className="pr-btn pr-btn-soft" disabled={busy} onClick={() => run(parentAPI.skipPlanAhead, (d) => (
              !d.hasSubscription ? 'The plan has ended. You’re back on the free pilot.'
                : d.status === 'PAST_DUE' ? 'The month ended and the payment failed.'
                  : `The month ended and the plan renewed until ${day(d.currentPeriodEnd)}.`))}>{late ? 'Skip ahead a week' : 'Skip ahead a month'}</button>
          </div>
        )}
      </section>

      {plan?.payments?.length > 0 && (
        <section className="pr-card">
          <h2>Test receipts</h2>
          {plan.payments.map((p) => (
            <div key={p.reference} className="pr-line">
              <div>
                <strong>{money(p.amount)}, {wayName(p.method)}</strong>
                <div className="pr-quiet">For {day(p.periodStart)} to {day(p.periodEnd)}<br />Reference {p.reference}</div>
              </div>
              <span className={`pr-pill ${p.status === 'SUCCEEDED' ? 'pr-pill-good' : 'pr-pill-warn'}`}>{p.status === 'SUCCEEDED' ? 'Paid' : 'Didn’t go through'}</span>
            </div>
          ))}
        </section>
      )}

      {paying && <Checkout price={plan.planPrice} onCancel={() => setPaying(false)} onPaid={paid} onDeclined={onChange} />}
    </>
  );
}

function Checkout({ price, onCancel, onPaid, onDeclined }) {
  const [method, setMethod] = useState('TEST_UPI');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  const submit = async (e) => {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      const { data } = await parentAPI.payForPlan(method);
      if (data.payments[0].status === 'SUCCEEDED') { onPaid(data); return; }
      onDeclined(data);
      setError('That payment was declined, and nothing changed. Try another way to pay.');
    } catch (err) {
      setError(problem(err));
    }
    setBusy(false);
  };

  return (
    <div className="pr-backdrop" role="dialog" aria-modal="true" aria-labelledby="checkout-title">
      <form className="pr-modal" onSubmit={submit}>
        <h2 id="checkout-title">Family plan, {money(price)} a month</h2>
        <p>This is a practice checkout. No money moves, so there’s nowhere to type a card or UPI ID.</p>
        {error && <p role="alert" className="pr-alert is-bad">{error}</p>}
        <fieldset className="pr-ways">
          <legend>How would you like to pay?</legend>
          {WAYS.map(([key, name, about]) => (
            <label key={key} className={`pr-way ${method === key ? 'is-on' : ''}`}>
              <input type="radio" name="plan-method" value={key} checked={method === key} onChange={() => setMethod(key)} />
              <span><strong>{name}</strong><span className="pr-quiet">{about}</span></span>
            </label>
          ))}
        </fieldset>
        <div className="pr-modal-foot">
          <button type="button" className="pr-btn pr-btn-ghost" onClick={onCancel}>Not now</button>
          <button type="submit" className="pr-btn pr-btn-primary" disabled={busy}>{busy ? 'Paying…' : `Pay ${money(price)} (test)`}</button>
        </div>
      </form>
    </div>
  );
}
