import React, { useState } from 'react';
import {
  ArrowRight,
  BookOpen,
  Calculator,
  Check,
  HeartHandshake,
  Lock,
  Menu,
  Mic,
  PenTool,
  ShieldCheck,
  Sparkles,
  X,
} from 'lucide-react';
import './landing.css';

const DEMOS = {
  math: {
    label: 'Arithmetic',
    band: 'Ages 6–7 · Two-Digit Subtraction',
    question: '42 − 17 = ?',
    attempt: 'Child answered: 35',
    tag: 'Smaller-from-larger error detected',
    hint: 'Let’s trade 1 ten-rod for 10 ones cubes! Now we have 3 tens and 12 ones to take away 7.',
    parentNote: 'Parent summary: “Practicing regrouping tens to ones — zero spoilers shown.”',
    blocks: { rods: 3, cubes: 12 },
  },
  reading: {
    label: 'Reading',
    band: 'Ages 6–7 · Silent-E Words',
    question: 'Read aloud: “cape”',
    attempt: 'Read as: “cap”',
    tag: 'Silent-E omission detected',
    hint: 'Look at the sneaky magic “e” at the end! It makes the “a” say its own name.',
    parentNote: 'Parent summary: “Strengthening long-vowel silent-e patterns with read-aloud coaching.”',
    blocks: null,
  },
  writing: {
    label: 'Writing',
    band: 'Ages 4–5 · Letter Tracing',
    question: 'Trace the letter “b”',
    attempt: 'Stroke started like “d”',
    tag: 'b/d directionality reversal',
    hint: 'Start at the top for the tall bat first, then bounce the ball to the right!',
    parentNote: 'Parent summary: “Gentle visual cue for b/d orientation — zero raw images uploaded.”',
    blocks: null,
  },
};

export default function LandingPage({
  isAuthenticated,
  user,
  onSignIn,
  onSignUp,
  onDashboard,
  onLogout,
}) {
  const [menuOpen, setMenuOpen] = useState(false);
  const [activeDemo, setActiveDemo] = useState('math');
  const demo = DEMOS[activeDemo];

  const jump = (id) => {
    setMenuOpen(false);
    document.getElementById(id)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  };

  const primaryCtaLabel = isAuthenticated
    ? user?.role === 'parent'
      ? 'Open Parent Dashboard'
      : 'Open Dashboard'
    : 'Start Free for Your Family';

  return (
    <div className="lp">
      <a className="lp-skip" href="#lp-main">Skip to content</a>

      <header className="lp-nav">
        <a className="lp-brand" href="/">
          <span className="lp-mark" aria-hidden="true">M</span>
          MySlate
        </a>

        <nav aria-label="Main" className={`lp-links ${menuOpen ? 'is-open' : ''}`}>
          <button type="button" onClick={() => jump('lp-loops')}>Subjects</button>
          <button type="button" onClick={() => jump('lp-how')}>How it teaches</button>
          <button type="button" onClick={() => jump('lp-safety')}>Safety pledge</button>
          <button type="button" onClick={() => jump('lp-plan')}>Family plan</button>
        </nav>

        <div className="lp-actions">
          {isAuthenticated ? (
            <>
              <button type="button" className="lp-btn lp-btn-quiet" onClick={onLogout}>Sign out</button>
              <button type="button" className="lp-btn lp-btn-primary" onClick={onDashboard}>{primaryCtaLabel}</button>
            </>
          ) : (
            <>
              <button type="button" className="lp-btn lp-btn-quiet" onClick={onSignIn}>Parent sign in</button>
              <button type="button" className="lp-btn lp-btn-primary" onClick={onSignUp}>Get started</button>
            </>
          )}
          <button
            type="button"
            className="lp-menu"
            aria-expanded={menuOpen}
            aria-label={menuOpen ? 'Close menu' : 'Open menu'}
            onClick={() => setMenuOpen(!menuOpen)}
          >
            {menuOpen ? <X size={18} /> : <Menu size={18} />}
          </button>
        </div>
      </header>

      <main id="lp-main">
        <section className="lp-hero" aria-labelledby="lp-hero-title">
          <div>
            <span className="lp-eyebrow">
              <Sparkles size={14} aria-hidden="true" />
              1-on-1 Private AI Tutor · Ages 4–9
            </span>
            <h1 id="lp-hero-title">
              A calm tutor that figures out <em>why</em> your child got stuck.
            </h1>
            <p className="lp-lede">
              MySlate teaches reading, writing, and arithmetic through short 10-minute sessions.
              No ads, no leaderboards, no spoilers — just hands-on blocks, gentle hints, and clear mastery updates for parents.
            </p>
            <div className="lp-cta-row">
              <button
                type="button"
                className="lp-btn lp-btn-primary lp-btn-lg"
                onClick={isAuthenticated ? onDashboard : onSignUp}
              >
                {primaryCtaLabel}
                <ArrowRight size={18} aria-hidden="true" />
              </button>
              <button type="button" className="lp-btn lp-btn-soft lp-btn-lg" onClick={() => jump('lp-safety')}>
                <ShieldCheck size={18} aria-hidden="true" />
                Read Safety Pledge
              </button>
            </div>
            <div className="lp-trust">
              <span><Lock size={15} aria-hidden="true" /> COPPA Zero-PII</span>
              <span><HeartHandshake size={15} aria-hidden="true" /> Up to 4 kids per family</span>
              <span><BookOpen size={15} aria-hidden="true" /> Ages 4–5, 6–7 &amp; 8–9</span>
            </div>
          </div>

          <aside className="lp-demo" aria-label="Interactive misconception diagnosis preview">
            <div className="lp-demo-head">
              <span className="lp-demo-chip">{demo.band}</span>
              <div className="lp-demo-tabs" role="tablist" aria-label="Subject preview">
                {Object.entries(DEMOS).map(([key, item]) => (
                  <button
                    key={key}
                    type="button"
                    role="tab"
                    aria-selected={activeDemo === key}
                    className={activeDemo === key ? 'is-on' : ''}
                    onClick={() => setActiveDemo(key)}
                  >
                    {item.label}
                  </button>
                ))}
              </div>
            </div>

            <div className="lp-demo-q">
              <small>{demo.attempt}</small>
              <strong>{demo.question}</strong>
              {demo.blocks && (
                <div className="lp-demo-blocks" aria-label="Base ten blocks visual">
                  {Array.from({ length: demo.blocks.rods }).map((_, i) => <span key={`r-${i}`} className="lp-rod" />)}
                  {Array.from({ length: demo.blocks.cubes }).map((_, i) => <span key={`c-${i}`} className="lp-cube" />)}
                </div>
              )}
            </div>

            <div className="lp-demo-diag">
              <span>{demo.tag}</span>
              <p>{demo.hint}</p>
            </div>

            <div className="lp-demo-parent">
              <ShieldCheck size={18} aria-hidden="true" />
              <span>{demo.parentNote}</span>
            </div>
          </aside>
        </section>

        <section id="lp-loops" className="lp-section">
          <div className="lp-wrap">
            <div className="lp-sec-head">
              <span className="lp-eyebrow">Three Foundations</span>
              <h2>Mastery-first loops built for early learners.</h2>
              <p>Every session targets one atomic skill at a time with large tactile tap targets and zero distracting popups.</p>
            </div>

            <div className="lp-grid-3">
              <article className="lp-card">
                <div className="lp-icon-tile"><Calculator size={24} aria-hidden="true" /></div>
                <h3>Visual Arithmetic Studio</h3>
                <p>Base-10 blocks, interactive number lines, and step-by-step regrouping cards that catch place-value and carry errors early.</p>
                <span className="lp-tag lp-tag-live">Live in MVP #1</span>
              </article>

              <article className="lp-card">
                <div className="lp-icon-tile"><Mic size={24} aria-hidden="true" /></div>
                <h3>Voice-First Reading Coach</h3>
                <p>Gentle phonics read-aloud cues, word-by-word tracking, and targeted help for silent-e, digraphs, and short vowels.</p>
                <span className="lp-tag">In Studio</span>
              </article>

              <article className="lp-card">
                <div className="lp-icon-tile"><PenTool size={24} aria-hidden="true" /></div>
                <h3>Writing &amp; Tracing Slate</h3>
                <p>Touch-friendly letter tracing with stroke directionality checks for b/d and p/q reversals plus phonetic spelling practice.</p>
                <span className="lp-tag">In Studio</span>
              </article>
            </div>
          </div>
        </section>

        <section id="lp-how" className="lp-section">
          <div className="lp-wrap">
            <div className="lp-sec-head">
              <span className="lp-eyebrow">4-Step Remediation Ladder</span>
              <h2>Never just marks “wrong” — steps down calmly until it clicks.</h2>
              <p>Our adaptive engine separates hasty guesses from genuine misconceptions and offers a warm break whenever fatigue shows up.</p>
            </div>

            <div className="lp-ladder">
              <div className="lp-step">
                <div className="lp-step-num">0</div>
                <h3>Right-Sized Practice</h3>
                <p>Picks questions at your child’s exact developmental band (`4-5`, `6-7`, or `8-9`) and recall half-life.</p>
              </div>
              <div className="lp-step">
                <div className="lp-step-num">1</div>
                <h3>Isolate One Skill</h3>
                <p>Two misses trigger gentle isolation mode with a short, spoiler-free hint — plus a quick probe when two causes look alike.</p>
              </div>
              <div className="lp-step">
                <div className="lp-step-num">2</div>
                <h3>Step to Prerequisite</h3>
                <p>Quietly revisits the building-block skill underneath before climbing back up with a confidence-restore star item.</p>
              </div>
              <div className="lp-step">
                <div className="lp-step-num">3</div>
                <h3>Hands-On Manipulative</h3>
                <p>Switches to tactile blocks or a number line where finishing the interaction builds intuition instead of frustration.</p>
              </div>
            </div>
          </div>
        </section>

        <section id="lp-safety" className="lp-section">
          <div className="lp-wrap">
            <div className="lp-pledge">
              <div>
                <span className="lp-eyebrow">COPPA Safety Pledge</span>
                <h2 style={{ margin: '12px 0', fontSize: 'clamp(1.7rem, 3vw, 2.3rem)', fontWeight: 800 }}>
                  Privacy built into the database — not just a policy page.
                </h2>
                <p style={{ color: 'var(--muted)', lineHeight: 1.65 }}>
                  Every child account is owned by a verified parent. Child learning tokens can only reach the distraction-free studio API — never billing, messaging, or external links.
                </p>
              </div>
              <ul className="lp-pledge-list">
                <li>
                  <strong><ShieldCheck size={16} color="#10b981" /> Nicknames Only</strong>
                  <span>Letters only — database rules block phone numbers, emails, and URLs.</span>
                </li>
                <li>
                  <strong><Lock size={16} color="#10b981" /> Age Bands, Not Birthdates</strong>
                  <span>Only 4–5, 6–7, or 8–9 is stored, plus a hashed optional 4-digit PIN.</span>
                </li>
                <li>
                  <strong><HeartHandshake size={16} color="#10b981" /> Calm Distress Pause</strong>
                  <span>If a child seems upset, the session pauses warmly and alerts the parent.</span>
                </li>
                <li>
                  <strong><Sparkles size={16} color="#10b981" /> Zero Ads or Rankings</strong>
                  <span>Leaderboards are permanently disabled. Streaks reward gentle daily habit.</span>
                </li>
              </ul>
            </div>
          </div>
        </section>

        <section id="lp-plan" className="lp-section">
          <div className="lp-wrap">
            <div className="lp-plan-card">
              <div>
                <span className="lp-eyebrow" style={{ background: 'rgba(255,90,54,0.2)', borderColor: 'rgba(255,122,69,0.4)', color: '#ffb4a3' }}>
                  Simple Family Plan
                </span>
                <h2 style={{ margin: '14px 0 12px', fontSize: 'clamp(1.75rem, 3.2vw, 2.5rem)', fontWeight: 800 }}>
                  One calm home plan for every kid in your house.
                </h2>
                <p>
                  During our early family pilot, accounts start free with full access to Visual Arithmetic,
                  parent mastery summaries, and child-safety alerts. Paid family billing will stay flat per household — never per-child upsells.
                </p>
                <div className="lp-cta-row" style={{ marginTop: 22 }}>
                  <button type="button" className="lp-btn lp-btn-primary lp-btn-lg" onClick={isAuthenticated ? onDashboard : onSignUp}>
                    {primaryCtaLabel}
                    <ArrowRight size={18} aria-hidden="true" />
                  </button>
                </div>
              </div>
              <div className="lp-price-box">
                <div className="lp-price">₹0 <small>/ pilot month</small></div>
                <div style={{ fontSize: '0.84rem', color: '#ffb4a3', fontWeight: 600 }}>
                  Planned Family Monthly: ₹799/mo · up to 4 children
                </div>
                <ul className="lp-plan-list">
                  <li><Check size={16} color="#34d399" /> Up to 4 zero-PII child profiles with PIN lock</li>
                  <li><Check size={16} color="#34d399" /> Deterministic-first hints (no spoilers, fast replies)</li>
                  <li><Check size={16} color="#34d399" /> Plain-language “Strong vs. Practicing next” summary</li>
                  <li><Check size={16} color="#34d399" /> Instant parent safety alerts &amp; calm distress pause</li>
                </ul>
              </div>
            </div>
          </div>
        </section>
      </main>

      <footer className="lp-foot">
        <div className="lp-foot-inner">
          <span>© {new Date().getFullYear()} MySlate · Private AI Tutor for Ages 4–9</span>
          <div className="lp-foot-links">
            <button type="button" onClick={() => jump('lp-safety')}>Safety Pledge</button>
            <button type="button" onClick={isAuthenticated ? onDashboard : onSignIn}>
              {isAuthenticated ? 'Dashboard' : 'Parent Sign In'}
            </button>
          </div>
        </div>
      </footer>
    </div>
  );
}
