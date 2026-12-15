import React, { useMemo, useState } from 'react';
import { BookOpen, Bookmark, BookmarkCheck, CirclePlay, Search, Sparkles, Star } from 'lucide-react';
import { usePortal } from '../StudentPortal';
import { portalAPI, errorText } from '../studentApi';
import {
  AsyncBlock, PageHead, Panel, asList, fmtMoney, go, toneFor, useAsync, useToast,
} from '../ui';

export default function CatalogPage() {
  const { enrolledIds, startEnrollment } = usePortal();
  const toast = useToast();
  const catalog = useAsync(() => portalAPI.catalog(), []);
  const [search, setSearch] = useState('');
  const [category, setCategory] = useState('ALL');
  const [priceFilter, setPriceFilter] = useState('ALL');
  const [sortBy, setSortBy] = useState('default');
  const [busyId, setBusyId] = useState(null);

  const items = useMemo(() => asList(catalog.data), [catalog.data]);

  const categories = useMemo(() => {
    const seen = new Set();
    items.forEach((c) => {
      const cat = (c.category || 'General').trim();
      if (cat) seen.add(cat);
    });
    return ['ALL', ...Array.from(seen).sort((a, b) => a.localeCompare(b))];
  }, [items]);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    const list = items.filter((c) => {
      if (q) {
        const hay = `${c.title || ''} ${c.description || ''} ${c.category || ''} ${c.instructorName || ''}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      if (category !== 'ALL') {
        const cat = (c.category || 'General').trim();
        if (cat.toLowerCase() !== category.toLowerCase()) return false;
      }
      const payable = Number(c.finalPayableAmount ?? c.price ?? 0);
      const isFree = Boolean(c.isFree ?? c.free) || payable <= 0;
      if (priceFilter === 'FREE' && !isFree) return false;
      if (priceFilter === 'PAID' && isFree) return false;
      return true;
    });

    const sorted = [...list];
    if (sortBy === 'rating') {
      sorted.sort((a, b) => (b.averageRating ?? -1) - (a.averageRating ?? -1) || (b.totalReviews ?? 0) - (a.totalReviews ?? 0));
    } else if (sortBy === 'price_asc') {
      sorted.sort((a, b) => Number(a.isFree ? 0 : (a.finalPayableAmount ?? a.price ?? 0)) - Number(b.isFree ? 0 : (b.finalPayableAmount ?? b.price ?? 0)));
    } else if (sortBy === 'price_desc') {
      sorted.sort((a, b) => Number(b.isFree ? 0 : (b.finalPayableAmount ?? b.price ?? 0)) - Number(a.isFree ? 0 : (a.finalPayableAmount ?? a.price ?? 0)));
    } else if (sortBy === 'lectures') {
      sorted.sort((a, b) => (b.totalLectures ?? 0) - (a.totalLectures ?? 0));
    }
    return sorted;
  }, [items, search, category, priceFilter, sortBy]);

  const handleEnroll = async (course) => {
    setBusyId(course.id);
    try {
      await startEnrollment(course);
    } finally {
      setBusyId(null);
    }
  };

  const toggleBookmark = async (course) => {
    try {
      if (course.bookmarked) {
        await portalAPI.removeCourseBookmark(course.id);
        toast(`Removed “${course.title}” from bookmarks.`);
      } else {
        await portalAPI.addBookmark(course.id);
        toast(`Saved “${course.title}” to bookmarks.`);
      }
      catalog.reload();
    } catch (err) {
      toast(errorText(err, 'Could not update bookmark.'), 'error');
    }
  };

  return (
    <>
      <PageHead
        eyebrow="Course catalog"
        title="Explore courses"
        description="Browse all published courses, filter by topic or price, and enrol in free or paid classes."
      />

      <Panel>
        <div className="sp-row" style={{ gap: 12, flexWrap: 'wrap', alignItems: 'flex-end' }}>
          <div className="sp-field" style={{ flex: '2 1 240px' }}>
            <label htmlFor="cat-search">Search catalog</label>
            <div style={{ position: 'relative' }}>
              <Search size={15} aria-hidden="true" style={{ position: 'absolute', left: 11, top: 11, color: 'var(--sp-muted)' }} />
              <input
                id="cat-search"
                type="search"
                className="sp-input"
                style={{ paddingLeft: 32, width: '100%' }}
                placeholder="Search by title, skill, or instructor"
                value={search}
                onChange={(e) => setSearch(e.target.value)}
              />
            </div>
          </div>

          <div className="sp-field" style={{ flex: '1 1 160px' }}>
            <label htmlFor="cat-filter">Category</label>
            <select id="cat-filter" className="sp-select" value={category} onChange={(e) => setCategory(e.target.value)}>
              {categories.map((cat) => (
                <option key={cat} value={cat}>{cat === 'ALL' ? 'All categories' : cat}</option>
              ))}
            </select>
          </div>

          <div className="sp-field" style={{ flex: '1 1 130px' }}>
            <label htmlFor="cat-price">Pricing</label>
            <select id="cat-price" className="sp-select" value={priceFilter} onChange={(e) => setPriceFilter(e.target.value)}>
              <option value="ALL">Free & paid</option>
              <option value="FREE">Free only</option>
              <option value="PAID">Paid only</option>
            </select>
          </div>

          <div className="sp-field" style={{ flex: '1 1 150px' }}>
            <label htmlFor="cat-sort">Sort by</label>
            <select id="cat-sort" className="sp-select" value={sortBy} onChange={(e) => setSortBy(e.target.value)}>
              <option value="default">Featured</option>
              <option value="rating">Highest rated</option>
              <option value="lectures">Most lectures</option>
              <option value="price_asc">Price: low to high</option>
              <option value="price_desc">Price: high to low</option>
            </select>
          </div>
        </div>
      </Panel>

      <Panel
        title={`Published courses${catalog.data ? ` (${filtered.length})` : ''}`}
        description="Enrolled courses open straight into your workspace; free courses enrol in one click."
      >
        <AsyncBlock
          state={{ ...catalog, data: catalog.data ? filtered : undefined }}
          emptyTitle="No courses match your filters"
          empty="Try clearing a filter or searching with broader keywords."
          emptyAction={(search || category !== 'ALL' || priceFilter !== 'ALL') ? (
            <button
              type="button"
              className="sp-btn sp-btn-ghost sp-btn-sm"
              onClick={() => { setSearch(''); setCategory('ALL'); setPriceFilter('ALL'); setSortBy('default'); }}
            >
              Reset filters
            </button>
          ) : null}
          rows={6}
        >
          {(list) => (
            <div className="sp-folders">
              {list.map((c) => {
                const enrolled = enrolledIds.has(Number(c.id)) || Boolean(c.enrolled);
                const payable = Number(c.finalPayableAmount ?? c.price ?? 0);
                const isFree = Boolean(c.isFree ?? c.free) || payable <= 0;
                const leadInstructor = c.instructors?.[0]?.name || c.instructorName || 'Instructor';
                return (
                  <article key={c.id} className="sp-folder" data-tone={toneFor(c.id)}>
                    <div className="sp-between" style={{ gap: 8, alignItems: 'flex-start' }}>
                      <span className="sp-pill sp-pill-blue">{c.category || 'General'}</span>
                      <button
                        type="button"
                        className="sp-btn sp-btn-ghost sp-btn-sm"
                        style={{ padding: '0 8px' }}
                        onClick={() => toggleBookmark(c)}
                        aria-label={c.bookmarked ? `Remove bookmark for ${c.title}` : `Bookmark ${c.title}`}
                        title={c.bookmarked ? 'Bookmarked' : 'Bookmark course'}
                      >
                        {c.bookmarked ? <BookmarkCheck size={15} /> : <Bookmark size={15} />}
                      </button>
                    </div>

                    <h3 style={{ marginTop: 4 }}>{c.title}</h3>
                    <span className="sp-muted sp-small">{leadInstructor}</span>
                    {c.description && (
                      <p className="sp-small sp-muted" style={{ margin: '4px 0 0', display: '-webkit-box', WebkitLineClamp: 2, WebkitBoxOrient: 'vertical', overflow: 'hidden' }}>
                        {c.description}
                      </p>
                    )}

                    <div className="sp-folder-meta" style={{ marginTop: 'auto', paddingTop: 8 }}>
                      <span className="sp-row" style={{ gap: 8 }}>
                        <span><BookOpen size={13} aria-hidden="true" style={{ verticalAlign: -2, marginRight: 4 }} />{c.totalLectures ?? 0} lectures</span>
                        <span>
                          {c.averageRating != null && (c.totalReviews ?? 0) > 0
                            ? <><Star size={13} aria-hidden="true" style={{ verticalAlign: -2, marginRight: 3 }} />{Number(c.averageRating).toFixed(1)} ({c.totalReviews})</>
                            : <><Sparkles size={13} aria-hidden="true" style={{ verticalAlign: -2, marginRight: 3 }} />New</>}
                        </span>
                      </span>
                      <strong className="sp-num">{isFree ? 'Free' : fmtMoney(payable)}</strong>
                    </div>

                    <div className="sp-folder-foot">
                      {enrolled ? (
                        <button type="button" className="sp-btn sp-btn-dark sp-btn-sm" onClick={() => go(`course/${c.id}`)}>
                          <CirclePlay size={15} aria-hidden="true" />Open course
                        </button>
                      ) : (
                        <button
                          type="button"
                          className="sp-btn sp-btn-primary sp-btn-sm"
                          disabled={busyId === c.id}
                          onClick={() => handleEnroll(c)}
                        >
                          {busyId === c.id ? 'Enrolling…' : isFree ? 'Enroll free' : `Buy · ${fmtMoney(payable)}`}
                        </button>
                      )}
                    </div>
                  </article>
                );
              })}
            </div>
          )}
        </AsyncBlock>
      </Panel>
    </>
  );
}
