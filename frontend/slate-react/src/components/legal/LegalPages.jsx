import React, { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { authAPI } from '../../services/api';
import { authErrorMessage } from '../../utils/authError';
import Pip from '../Pip';
import './legal.css';

// Set these when building the site. Nothing is invented here if they are missing.
const OPERATOR = import.meta.env.VITE_OPERATOR_NAME;
const CONTACT = import.meta.env.VITE_SUPPORT_EMAIL;

function Page({ children }) {
  return (
    <div className="lg">
      <main className="lg-page">
        <Link className="brand" to="/"><img src="/slate.svg" alt="" />MySlate</Link>
        {children}
      </main>
    </div>
  );
}

function PilotNote() {
  return <p className="lg-note">MySlate is a pilot. This page describes how it works today and is waiting for legal review, so the wording may change. We’ll ask for your consent again if anything important does.</p>;
}

function Contact() {
  return (
    <>
      <h2>Who we are and how to reach us</h2>
      <p>{OPERATOR ? `MySlate is run by ${OPERATOR}. ` : 'The name of the organisation running MySlate will be published here before the pilot opens to families. '}
        {CONTACT ? <>Write to <a href={`mailto:${CONTACT}`}>{CONTACT}</a>.</> : 'A contact address will be published here too.'}</p>
    </>
  );
}

export function PrivacyPage() {
  return (
    <Page>
      <h1>Privacy policy</h1>
      <p>Version 2026-12-25</p>
      <PilotNote />

      <h2>The short version</h2>
      <p>A parent or guardian owns the account and must agree before a child can use MySlate. We keep a nickname, an age range and practice results. We don’t show ads, sell information or let children talk to other people. You can download or permanently delete your child’s information at any time.</p>

      <h2>What we keep about you</h2>
      <ul>
        <li>Your name, email address and a scrambled form of your password. If you use Google, we receive your name and email address from Google.</li>
        <li>When you gave or withdrew consent, and whether you opened a progress summary.</li>
        <li>Whether you asked for the weekly email, and which weeks we sent it.</li>
        <li>Your plan. The pilot is free, and we don’t ask for a payment card.</li>
      </ul>

      <h2>What we keep about your child</h2>
      <ul>
        <li>A nickname made of letters only, an age range (4–5, 6–7 or 8–9), a cartoon picture, a daily goal, the language you’d like hints in and, if you set one, a scrambled PIN.</li>
        <li>The questions they were asked, their maths answers, whether answers were right, how long they took, and how strong each skill looks.</li>
        <li>Safety alerts: what kind of concern it was, where it happened and when. The alert doesn’t include the words your child used.</li>
      </ul>
      <p>We don’t ask for a full name, birthday, address, school or photo of your child.</p>

      <h2>Reading aloud and handwriting</h2>
      <p>MySlate doesn’t receive or save recordings. When your child taps the microphone, the browser turns speech into text, and we receive only the text. Some browsers, including Chrome, send the sound to their own maker to do this, under that company’s privacy policy. Your child can always type instead.</p>
      <p>Letters traced on the screen are checked on the device. We receive only whether the letter looked right, not the drawing.</p>

      <h2>How we use it</h2>
      <p>To choose the next question, give hints, show you progress and warn you when something seems wrong. Most hints come from our own rules. For an unusual mistake we may send the question, the mistake and the age range to Google’s Gemini service to write a hint, after removing personal details.</p>

      <h2>Companies that help us</h2>
      <ul>
        <li>Render and Vercel can host the website and its servers.</li>
        <li>Neon stores the database.</li>
        <li>Brevo sends our emails to parents. If you turn on the weekly note, that email includes your child’s nickname and what they practised. It’s off until you turn it on, and every note has a link to stop it.</li>
        <li>Google provides sign-in, if you choose it, the website’s fonts, and the Gemini hints described above.</li>
      </ul>

      <h2>Your choices</h2>
      <p>In your dashboard, under Privacy, you can:</p>
      <ul>
        <li>download everything we hold about a child;</li>
        <li>permanently delete one child’s information;</li>
        <li>withdraw consent, which deletes the information of every child on the account;</li>
        <li>delete your whole account.</li>
      </ul>
      <p>Deletion takes effect straight away in the live database. Copies in our database provider’s backups last until those backups expire. Archiving a child hides their profile but keeps their information until you delete it.</p>

      <h2>How long we keep it</h2>
      <p>Until you delete it or close your account. If you delete your account, we remove your name and email address but may keep payment records where the law requires it.</p>

      <Contact />
    </Page>
  );
}

export function TermsPage() {
  return (
    <Page>
      <h1>Terms of use</h1>
      <p>Version 2026-12-25</p>
      <PilotNote />

      <h2>Who can have an account</h2>
      <p>You must be at least 18 and the parent or legal guardian of each child you add. Children use MySlate only through a session you open for them. Please keep your password to yourself.</p>

      <h2>What MySlate is</h2>
      <p>MySlate is extra practice in reading, writing and maths. It isn’t a school assessment, and it can’t diagnose dyslexia, dyscalculia, ADHD or any other condition. Progress is an estimate, and hints can sometimes be wrong. If you’re worried about your child’s learning, please talk to their teacher or a doctor.</p>

      <h2>Safety alerts have limits</h2>
      <p>MySlate looks for signs that a child is upset, pauses practice and tells you. It will miss some things and get others wrong. It isn’t an emergency service and doesn’t replace a grown-up nearby. If a child is in danger, call your local emergency number.</p>

      <h2>Cost</h2>
      <p>The pilot is free for up to four children. If we introduce a paid plan, we’ll show you the price first, and you’ll have to choose it. A free account never turns into a paid one by itself. The checkout under Family plan is only for practice: it takes no money and never asks for card details.</p>

      <h2>Using it fairly</h2>
      <p>Please use nicknames, not full names or contact details. Don’t try to get around the safety checks, copy the content in bulk or share your account outside your household. We may close accounts that put others at risk.</p>

      <h2>Stopping</h2>
      <p>You can delete a child’s information or your whole account at any time, under Privacy in your dashboard. See the <Link to="/privacy">privacy policy</Link>.</p>

      <h2>During the pilot</h2>
      <p>MySlate is still being tested. It may be unavailable at times, and features may change.</p>

      <Contact />
    </Page>
  );
}

/** Opened from the consent email. It needs a tap, so a mail scanner that opens links can’t give consent. */
export function ConsentConfirmPage() {
  const [params] = useSearchParams();
  const [state, setState] = useState('ask');
  const [error, setError] = useState('');

  const confirm = async () => {
    setState('busy');
    setError('');
    try {
      await authAPI.confirmConsent(params.get('token') || '');
      setState('done');
    } catch (err) {
      setError(authErrorMessage(err, 'We couldn’t confirm that just now. Please try again.'));
      setState('ask');
    }
  };

  return (
    <Page>
      <div className="lg-center">
        <Pip mood={state === 'done' ? 'happy' : 'hello'} size={110} />
        {state === 'done' ? (
          <>
            <h1>Thank you, you’re all set</h1>
            <p>You can now add your child and open their slate. You can change your mind at any time, under Privacy in your dashboard.</p>
            <Link className="lg-btn" to="/parent">Open my dashboard</Link>
          </>
        ) : (
          <>
            <h1>Confirm your consent</h1>
            <p>By confirming, you say that you’re the parent or legal guardian of the children you’ll add, and that you agree to MySlate keeping their nickname, age range and practice results as described in the <Link to="/privacy">privacy policy</Link>.</p>
            {error && <p role="alert" className="lg-bad">{error}</p>}
            <button type="button" className="lg-btn" disabled={state === 'busy'} onClick={confirm}>Yes, I give consent</button>
          </>
        )}
      </div>
    </Page>
  );
}

/** Opened from the weekly email, without signing in. Needs a tap, for the same reason as the consent page. */
export function StopWeeklyNotePage() {
  const [params] = useSearchParams();
  const [state, setState] = useState('ask');
  const [error, setError] = useState('');

  const stop = async () => {
    setState('busy');
    setError('');
    try {
      await authAPI.stopWeeklyNote(params.get('token') || '');
      setState('done');
    } catch (err) {
      setError(authErrorMessage(err, 'We couldn’t do that just now. Please try again.'));
      setState('ask');
    }
  };

  return (
    <Page>
      <div className="lg-center">
        <Pip mood={state === 'done' ? 'rest' : 'hello'} size={110} />
        {state === 'done' ? (
          <>
            <h1>Weekly notes are off</h1>
            <p>You can still read each week’s note under Progress in your dashboard, and turn the email back on there.</p>
            <Link className="lg-btn" to="/parent">Open my dashboard</Link>
          </>
        ) : (
          <>
            <h1>Stop the weekly note?</h1>
            <p>We’ll stop emailing you about your child’s week. Safety alerts and account emails will still arrive.</p>
            {error && <p role="alert" className="lg-bad">{error}</p>}
            <button type="button" className="lg-btn" disabled={state === 'busy'} onClick={stop}>Stop weekly notes</button>
          </>
        )}
      </div>
    </Page>
  );
}
