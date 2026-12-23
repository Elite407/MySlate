import React, { useCallback, useEffect, useState } from 'react';
import { ArrowLeft, Plus } from 'lucide-react';
import api from '../../services/api';

export default function InternalSkillsPage({ onHome }) {
  const [trees, setTrees] = useState([]);
  const [courseId, setCourseId] = useState('');
  const [name, setName] = useState('');
  const [band, setBand] = useState('4-5');
  const [parentId, setParentId] = useState('');
  const [qSubtopicId, setQSubtopicId] = useState('');
  const [qText, setQText] = useState('');
  const [qAnswer, setQAnswer] = useState('');
  const [qDifficulty, setQDifficulty] = useState('EASY');
  const [notice, setNotice] = useState(null);
  const [busy, setBusy] = useState(false);

  const loadTrees = useCallback(async () => {
    try {
      const res = await api.get('/admin/k3-skills/courses');
      const list = Array.isArray(res.data) ? res.data : [];
      setTrees(list);
      setCourseId((prev) => prev || String(list[0]?.courseId || ''));
    } catch (err) {
      setNotice({ ok: false, text: err.response?.data?.message || 'Could not load K-3 skill trees.' });
    }
  }, []);

  useEffect(() => { loadTrees(); }, [loadTrees]);

  const activeTree = trees.find((t) => String(t.courseId) === String(courseId)) || trees[0] || null;
  const effectiveQSubtopicId = qSubtopicId && (activeTree?.skills || []).some((s) => String(s.id) === String(qSubtopicId))
    ? qSubtopicId
    : String(activeTree?.skills?.[0]?.id || '');

  const submit = async (e) => {
    e.preventDefault();
    if (!activeTree || !name.trim()) return;
    setBusy(true);
    setNotice(null);
    try {
      await api.post(`/admin/k3-skills/courses/${activeTree.courseId}/subtopics`, {
        name: name.trim(),
        band,
        parentId: parentId ? Number(parentId) : null,
      });
      setName('');
      setParentId('');
      setNotice({ ok: true, text: 'Skill saved to curriculum tree.' });
      await loadTrees();
    } catch (err) {
      setNotice({ ok: false, text: err.response?.data?.message || 'Could not save skill.' });
    } finally {
      setBusy(false);
    }
  };

  const submitQuestion = async (e) => {
    e.preventDefault();
    if (!effectiveQSubtopicId || !qText.trim() || !qAnswer.trim()) return;
    setBusy(true);
    setNotice(null);
    try {
      await api.post(`/admin/k3-skills/subtopics/${effectiveQSubtopicId}/questions`, {
        questionText: qText.trim(),
        correctAnswer: qAnswer.trim(),
        difficulty: qDifficulty,
      });
      setQText('');
      setQAnswer('');
      setNotice({ ok: true, text: 'Practice question added to skill.' });
    } catch (err) {
      setNotice({ ok: false, text: err.response?.data?.message || 'Could not save practice question.' });
    } finally {
      setBusy(false);
    }
  };

  return (
    <main className="min-h-screen bg-[#fff8f5] text-[#1e1b19] p-6">
      <div className="max-w-5xl mx-auto space-y-6">
        <header className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h1 className="text-2xl font-extrabold">Internal K–3 Skill Tree Seeder</h1>
            <p className="text-sm text-[#5b403a]">Admin-only atomic skills with developmental bands (`4-5`, `6-7`, `8-9`) and prerequisite links.</p>
          </div>
          <button type="button" onClick={onHome} className="inline-flex items-center gap-2 rounded-full border border-[#e3beb6] bg-white px-4 py-2 text-sm font-bold">
            <ArrowLeft size={16} /> Back to MySlate
          </button>
        </header>

        {notice && (
          <div role={notice.ok ? 'status' : 'alert'} className={`rounded-2xl px-4 py-3 text-sm font-semibold border ${notice.ok ? 'bg-[#ecfdf5] border-[#a7f3d0] text-[#065f46]' : 'bg-[#fef2f2] border-[#fecaca] text-[#991b1b]'}`}>
            {notice.text}
          </div>
        )}

        <form onSubmit={submit} className="rounded-3xl bg-white border border-[#f2ece4] p-5 shadow-sm grid gap-4 md:grid-cols-4 items-end">
          <label className="flex flex-col gap-1 text-sm font-bold">
            Course
            <select className="rounded-xl border border-[#e3d8cd] bg-[#fdfbf9] px-3 py-2" value={courseId} onChange={(e) => setCourseId(e.target.value)}>
              {trees.map((t) => <option key={t.courseId} value={t.courseId}>{t.courseTitle}</option>)}
            </select>
          </label>
          <label className="flex flex-col gap-1 text-sm font-bold">
            Skill Name
            <input className="rounded-xl border border-[#e3d8cd] bg-[#fdfbf9] px-3 py-2" required value={name} onChange={(e) => setName(e.target.value)} placeholder="e.g. Silent-E Words" />
          </label>
          <label className="flex flex-col gap-1 text-sm font-bold">
            Age Band
            <select className="rounded-xl border border-[#e3d8cd] bg-[#fdfbf9] px-3 py-2" value={band} onChange={(e) => setBand(e.target.value)}>
              <option value="4-5">4-5</option>
              <option value="6-7">6-7</option>
              <option value="8-9">8-9</option>
            </select>
          </label>
          <label className="flex flex-col gap-1 text-sm font-bold">
            Prerequisite
            <select className="rounded-xl border border-[#e3d8cd] bg-[#fdfbf9] px-3 py-2" value={parentId} onChange={(e) => setParentId(e.target.value)}>
              <option value="">None (root)</option>
              {(activeTree?.skills || []).map((s) => <option key={s.id} value={s.id}>{s.name} ({s.band})</option>)}
            </select>
          </label>
          <button type="submit" disabled={busy || !activeTree} className="md:col-span-4 justify-self-start inline-flex items-center gap-2 rounded-full bg-[#ff5a36] text-white px-5 py-2.5 text-sm font-bold">
            <Plus size={16} /> Add / Update Skill
          </button>
        </form>

        <form onSubmit={submitQuestion} className="rounded-3xl bg-white border border-[#f2ece4] p-5 shadow-sm grid gap-4 md:grid-cols-4 items-end">
          <label className="flex flex-col gap-1 text-sm font-bold">
            Skill
            <select className="rounded-xl border border-[#e3d8cd] bg-[#fdfbf9] px-3 py-2" value={effectiveQSubtopicId} onChange={(e) => setQSubtopicId(e.target.value)}>
              {(activeTree?.skills || []).map((s) => <option key={s.id} value={s.id}>{s.name} ({s.band})</option>)}
            </select>
          </label>
          <label className="flex flex-col gap-1 text-sm font-bold">
            Prompt Text
            <input className="rounded-xl border border-[#e3d8cd] bg-[#fdfbf9] px-3 py-2" required value={qText} onChange={(e) => setQText(e.target.value)} placeholder='e.g. Read aloud: "rain"' />
          </label>
          <label className="flex flex-col gap-1 text-sm font-bold">
            Answer Word
            <input className="rounded-xl border border-[#e3d8cd] bg-[#fdfbf9] px-3 py-2" required value={qAnswer} onChange={(e) => setQAnswer(e.target.value)} placeholder="e.g. rain" />
          </label>
          <label className="flex flex-col gap-1 text-sm font-bold">
            Difficulty
            <select className="rounded-xl border border-[#e3d8cd] bg-[#fdfbf9] px-3 py-2" value={qDifficulty} onChange={(e) => setQDifficulty(e.target.value)}>
              <option value="EASY">EASY</option>
              <option value="MEDIUM">MEDIUM</option>
              <option value="HARD">HARD</option>
            </select>
          </label>
          <button type="submit" disabled={busy || !effectiveQSubtopicId} className="md:col-span-4 justify-self-start inline-flex items-center gap-2 rounded-full bg-[#1e1b19] text-white px-5 py-2.5 text-sm font-bold">
            <Plus size={16} /> Add Practice Question
          </button>
        </form>

        {trees.map((tree) => (
          <section key={tree.courseId} className="rounded-3xl bg-white border border-[#f2ece4] p-6 shadow-sm space-y-3">
            <div className="flex flex-wrap justify-between gap-2">
              <h2 className="text-lg font-extrabold">{tree.courseTitle}</h2>
              <span className="text-xs font-bold px-3 py-1 rounded-full bg-[#fff4ee] text-[#b52603]">{tree.skills.length} skills</span>
            </div>
            <div className="grid sm:grid-cols-2 lg:grid-cols-3 gap-3">
              {tree.skills.map((s) => (
                <div key={s.id} className="rounded-2xl border border-[#f2ece4] bg-[#fdfbf9] p-3 text-sm">
                  <div className="flex justify-between gap-2">
                    <strong>{s.name}</strong>
                    <span className="text-xs font-bold px-2 py-0.5 rounded-full bg-[#ecfdf5] text-[#047857]">{s.band}</span>
                  </div>
                  <div className="text-xs text-[#78716c] mt-1">
                    {s.parentName ? `Prereq: ${s.parentName}` : 'Root skill'} · <code>{s.slug}</code>
                  </div>
                </div>
              ))}
            </div>
          </section>
        ))}
      </div>
    </main>
  );
}
