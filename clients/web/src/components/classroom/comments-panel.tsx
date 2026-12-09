import { useQuery } from '@tanstack/react-query';
import { CheckCircle2, MessageSquare, RotateCcw } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { commentThreadsQuery, myEnrollmentsQuery, useCreateThread, useReply, useResolveThread } from '@/api/classroom';
import { AuthorRole, type CommentAnchor, type CommentTargetType, type CommentThread } from '@/api/generated/classroom';
import { Button } from '@/components/ui/button';
import { Card } from '@/components/ui/card';
import { cn } from '@/lib/cn';

const MAX = 2000;

interface CommentsPanelProps {
  targetType: CommentTargetType;
  targetId: string;
  /** Set when a tutor looks at a student's object; the learner's own view leaves it out. */
  studentId?: string;
  /** A passage of the essay the next thread is attached to (AC-25.01.1); cleared by `onClearAnchor`. */
  anchor?: CommentAnchor | null;
  onClearAnchor?: () => void;
  /** Shown under the form when the screen lets the reader pick a passage. */
  anchorHint?: string;
}

/**
 * "Comments" in context (EP-25): threads on a submission, task or week between the learner and their tutor.
 * Text is shown as plain text, never as HTML (T-F5-03). A learner without a tutor does not see the panel
 * (AC-25.01.5).
 */
export function CommentsPanel(props: CommentsPanelProps) {
  const enrollments = useQuery({ ...myEnrollmentsQuery, enabled: !props.studentId });
  if (!props.studentId) {
    const active = enrollments.data?.some((enrollment) => enrollment.status === 'ACTIVE');
    if (!active) {
      return null;
    }
  }
  return <Threads {...props} />;
}

function Threads({ targetType, targetId, studentId, anchor, onClearAnchor, anchorHint }: CommentsPanelProps) {
  const { t } = useTranslation();
  const threads = useQuery(commentThreadsQuery(targetType, targetId, studentId));
  const create = useCreateThread();
  const [draft, setDraft] = useState('');
  const submit = (event: FormEvent) => {
    event.preventDefault();
    const body = draft.trim();
    if (!body) return;
    create.mutate(
      { targetType, targetId, studentId: studentId ?? null, anchor: anchor ?? null, body },
      {
        onSuccess: () => {
          setDraft('');
          onClearAnchor?.();
        },
      },
    );
  };
  return (
    <Card className="flex flex-col gap-4" data-testid="comments-panel">
      <h2 className="flex items-center gap-2 text-title-3 font-semibold text-ink">
        <MessageSquare className="size-5" aria-hidden="true" />
        {t('classroom.comments.title')}
      </h2>
      {threads.isPending && <div className="h-16 animate-pulse rounded-lg bg-surface-sunken" aria-busy="true" />}
      {threads.isError && <p className="text-body text-danger">{t('errors.generic')}</p>}
      {threads.data?.length === 0 && <p className="text-body text-ink-muted">{t('classroom.comments.empty')}</p>}
      {threads.data?.map((thread) => (
        <Thread key={thread.threadId} thread={thread} />
      ))}
      <form onSubmit={submit} className="flex flex-col gap-2">
        <label htmlFor={`new-thread-${targetId}`} className="text-caption font-semibold text-ink">
          {t('classroom.comments.new')}
        </label>
        {anchor?.quote ? (
          <div className="flex flex-wrap items-center gap-2" data-testid="comment-anchor">
            <blockquote className="border-l-2 border-brand-accent pl-2 text-caption italic text-ink-muted">
              {t('classroom.comments.quote', { quote: anchor.quote })}
            </blockquote>
            {onClearAnchor && (
              <button
                type="button"
                className="text-caption font-semibold text-link hover:text-link-hover"
                onClick={onClearAnchor}
              >
                {t('classroom.comments.clearQuote')}
              </button>
            )}
          </div>
        ) : (
          anchorHint && <p className="text-caption text-ink-muted">{anchorHint}</p>
        )}
        <textarea
          id={`new-thread-${targetId}`}
          value={draft}
          maxLength={MAX}
          rows={3}
          onChange={(event) => setDraft(event.target.value)}
          className="rounded-lg border border-input bg-surface p-3 text-body text-ink"
        />
        <div className="flex items-center gap-3">
          <Button type="submit" variant="secondary" disabled={!draft.trim() || create.isPending}>
            {t('classroom.comments.send')}
          </Button>
          {create.isError && <span className="text-caption text-danger">{t('errors.generic')}</span>}
        </div>
      </form>
    </Card>
  );
}

function Thread({ thread }: { thread: CommentThread }) {
  const { t, i18n } = useTranslation();
  const reply = useReply();
  const resolve = useResolveThread();
  const [open, setOpen] = useState(!thread.resolved);
  const [draft, setDraft] = useState('');
  const time = new Intl.DateTimeFormat(i18n.language, { dateStyle: 'medium', timeStyle: 'short' });
  const send = (event: FormEvent) => {
    event.preventDefault();
    const body = draft.trim();
    if (!body) return;
    reply.mutate({ threadId: thread.threadId, body }, { onSuccess: () => setDraft('') });
  };
  return (
    <article
      className={cn('rounded-lg border border-border p-3', thread.resolved && 'bg-surface-sunken')}
      data-testid="comment-thread"
    >
      {thread.anchor?.quote && (
        <blockquote className="mb-2 border-l-2 border-brand-accent pl-2 text-caption italic text-ink-muted">
          {thread.anchor.quote}
        </blockquote>
      )}
      {thread.resolved && (
        <div className="mb-2 flex items-center justify-between gap-2">
          <span className="inline-flex items-center gap-1 text-caption font-semibold text-success">
            <CheckCircle2 className="size-4" aria-hidden="true" />
            {t('classroom.comments.resolved')}
          </span>
          <button
            type="button"
            className="text-caption font-semibold text-link hover:text-link-hover"
            onClick={() => setOpen((value) => !value)}
            aria-expanded={open}
          >
            {open ? t('classroom.comments.hide') : t('classroom.comments.show')}
          </button>
        </div>
      )}
      {open && (
        <>
          <ul className="flex flex-col gap-3">
            {thread.comments.map((comment) => (
              <li key={comment.commentId} className="flex flex-col gap-0.5">
                <div className="text-caption text-ink-muted">
                  <span
                    className={cn(
                      'font-semibold',
                      comment.authorRole === AuthorRole.Tutor ? 'text-brand-700 dark:text-brand-300' : 'text-ink',
                    )}
                  >
                    {comment.authorName}
                  </span>
                  {comment.authorRole === AuthorRole.Tutor && ` · ${t('classroom.comments.tutor')}`}
                  {` · ${time.format(comment.createdAt)}`}
                </div>
                {/* Plain text only: React escapes it, line breaks are kept by CSS (T-F5-03). */}
                <p className="whitespace-pre-wrap break-words text-body text-ink">{comment.body}</p>
              </li>
            ))}
          </ul>
          {!thread.resolved && (
            <form onSubmit={send} className="mt-3 flex flex-col gap-2">
              <textarea
                aria-label={t('classroom.comments.reply')}
                placeholder={t('classroom.comments.reply')}
                value={draft}
                maxLength={MAX}
                rows={2}
                onChange={(event) => setDraft(event.target.value)}
                className="rounded-lg border border-input bg-surface p-2 text-body text-ink"
              />
              <div className="flex flex-wrap gap-2">
                <Button type="submit" variant="secondary" disabled={!draft.trim() || reply.isPending}>
                  {t('classroom.comments.reply')}
                </Button>
                <Button
                  variant="ghost"
                  onClick={() => resolve.mutate({ threadId: thread.threadId, resolved: true })}
                  disabled={resolve.isPending}
                >
                  <CheckCircle2 className="size-4" aria-hidden="true" />
                  {t('classroom.comments.resolve')}
                </Button>
              </div>
            </form>
          )}
          {thread.resolved && (
            <Button
              variant="ghost"
              className="mt-2"
              onClick={() => resolve.mutate({ threadId: thread.threadId, resolved: false })}
              disabled={resolve.isPending}
            >
              <RotateCcw className="size-4" aria-hidden="true" />
              {t('classroom.comments.reopen')}
            </Button>
          )}
        </>
      )}
    </article>
  );
}
