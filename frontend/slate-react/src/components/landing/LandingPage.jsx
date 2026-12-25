import React, { useState } from 'react';
import { Link } from 'react-router-dom';
import Pip from '../Pip';
import { useSignInOptions } from '../auth/GoogleButton';
import './landing.css';

const FOLDERS = {
  maths: {
    label: 'Maths',
    ask: '42 − 17',
    answer: '35',
    hint: 'You took 2 from 7. Let’s swap one ten for ten ones, so there are enough to take 7 away.',
    note: 'Working on borrowing from the tens.',
  },
  reading: {
    label: 'Reading',
    ask: 'cape',
    answer: 'cap',
    hint: 'Look at the e on the end. It stays quiet, but it makes the a say its own name.',
    note: 'Working on words with a silent e.',
  },
  writing: {
    label: 'Writing',
    ask: 'b',
    answer: 'd',
    hint: 'Start at the top for the tall line, then push the round part out to the right.',
    note: 'Mixing up b and d, which is common at this age.',
  },
};

const STEPS = [
  ['A small hint', 'It points at the tricky part without giving the answer away.'],
  ['Just that skill', 'After two misses, practice narrows to the one idea causing trouble.'],
  ['The skill underneath', 'It goes back to what this builds on, like tens and ones before borrowing.'],
  ['Something to move', 'Numbers become blocks and number lines. Then it climbs back up.'],
];

export default function LandingPage({ isAuthenticated, user, onSignIn, onSignUp, onDashboard, onDemo, onLogout }) {
  const [open, setOpen] = useState('maths');
  const { demo } = useSignInOptions();
  const folder = FOLDERS[open];
  const start = isAuthenticated ? onDashboard : onSignUp;
  const startLabel = isAuthenticated ? (user?.role === 'parent' ? 'Open my dashboard' : 'Open dashboard') : 'Start free';

  return (
    <div className="lp">
      <a className="lp-skip" href="#lp-main">Skip to content</a>
      <header className="lp-nav">
        <Link className="brand" to="/"><img src="/slate.svg" alt="" />MySlate</Link>
        <nav aria-label="Main">
          <a href="#how">How it helps</a>
          <a href="#privacy">Privacy</a>
          <a href="#cost">Cost</a>
        </nav>
        <div className="lp-actions">
          {isAuthenticated
            ? <button type="button" className="lp-quiet" onClick={onLogout}>Sign out</button>
            : <button type="button" className="lp-quiet" onClick={onSignIn}>Sign in</button>}
          <button type="button" className="lp-btn" onClick={start}>{startLabel}</button>
        </div>
      </header>

      <main id="lp-main">
        <section className="lp-hero">
          <div>
            <h1>Learning, gently.</h1>
            <p className="lp-lede">
              A reading, writing and maths tutor for ages 4 to 9. When your child gets stuck, MySlate works out why
              and helps with one small step at a time.
            </p>
            <div className="lp-cta">
              <button type="button" className="lp-btn lp-btn-lg" onClick={start}>{startLabel}</button>
              {demo && !isAuthenticated && (
                <button type="button" className="lp-btn lp-btn-lg lp-btn-soft" onClick={onDemo}>Look around the demo family</button>
              )}
            </div>
            <p className="lp-small">Free during the pilot. No ads, no rankings.</p>
          </div>

          <div className={`lp-folder lp-${open}`}>
            <div className="lp-tabs" role="tablist" aria-label="See an example">
              {Object.entries(FOLDERS).map(([key, f]) => (
                <button key={key} type="button" role="tab" id={`tab-${key}`} aria-controls="lp-sheet" aria-selected={open === key} className={`lp-tab lp-${key}`} onClick={() => setOpen(key)}>
                  {f.label}
                </button>
              ))}
            </div>
            <div className="lp-pocket">
              <div className="lp-sheet" id="lp-sheet" role="tabpanel" aria-labelledby={`tab-${open}`}>
                <div className="lp-try">
                  <p><span>The question</span><b>{folder.ask}</b></p>
                  <p><span>Your child’s answer</span><b className="lp-hand">{folder.answer}</b></p>
                </div>
                <div className="lp-pip">
                  <Pip mood="think" size={84} />
                  <p>{folder.hint}</p>
                </div>
                <p className="lp-note"><span>What you’ll see</span>{folder.note}</p>
              </div>
            </div>
          </div>
        </section>

        <section id="how" className="lp-band">
          <div className="lp-wrap">
            <h2>One step down, then back up</h2>
            <p className="lp-sub">A wrong answer tells the tutor what to teach next. It never just says “wrong”.</p>
            <ol className="lp-stairs">
              {STEPS.map(([title, text]) => <li key={title}><h3>{title}</h3><p>{text}</p></li>)}
            </ol>
          </div>
        </section>

        <section className="lp-wrap lp-two">
          <div>
            <h2>You stay in the picture</h2>
            <p className="lp-sub">Your child gets a quiet screen of their own. You get the rest.</p>
          </div>
          <dl className="lp-list">
            <div><dt>Progress in plain words</dt><dd>What feels easy now, and what they’re practising next.</dd></div>
            <div><dt>An email if something’s wrong</dt><dd>If your child types that they’re upset or hurt, practice pauses and we ask you to check in.</dd></div>
            <div><dt>A grown-up check</dt><dd>Leaving your child’s screen needs your password, so they stay where you left them.</dd></div>
          </dl>
        </section>

        <section id="privacy" className="lp-wrap lp-two">
          <div>
            <h2>We know very little about them</h2>
            <p className="lp-sub">
              Nothing is set up until you agree. You can download or permanently delete everything yourself.{' '}
              <Link to="/privacy">Read the privacy policy</Link>
            </p>
          </div>
          <div className="lp-know">
            <div><h3>What we keep</h3><ul><li>A nickname</li><li>An age range</li><li>A cartoon picture</li><li>Practice results</li></ul></div>
            <div><h3>What we never ask for</h3><ul><li>Their full name</li><li>Their birthday</li><li>Photos or recordings</li><li>Address or school</li></ul></div>
          </div>
        </section>

        <section id="cost" className="lp-wrap">
          <div className="lp-cost">
            <Pip mood="happy" size={120} />
            <div>
              <h2>Free during the pilot</h2>
              <p>Up to four children on one account. Later we plan to charge ₹799 a month for the whole family. You’d choose to start paying; it never switches on by itself.</p>
            </div>
            <button type="button" className="lp-btn lp-btn-lg" onClick={start}>{startLabel}</button>
          </div>
        </section>
      </main>

      <footer className="lp-foot">
        <span>© {new Date().getFullYear()} MySlate</span>
        <nav aria-label="Legal"><Link to="/privacy">Privacy</Link><Link to="/terms">Terms</Link></nav>
      </footer>
    </div>
  );
}
