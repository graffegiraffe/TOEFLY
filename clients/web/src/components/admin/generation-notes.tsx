import { useTranslation } from 'react-i18next';
import { percent, reviewReasons } from '@/lib/admin-generation';

interface Generation {
  promptVersion?: unknown;
  model?: unknown;
  trust?: unknown;
  attempts?: unknown;
  solver?: { agreement?: unknown; agreementShare?: unknown; model?: unknown };
  similarity?: { maxCosine?: unknown; maxNgramOverlap?: unknown; longestCommonRunWords?: unknown };
  difficulty?: { bTarget?: unknown; bText?: unknown; cefrEstimate?: unknown };
  reasons?: unknown;
}

const text = (value: unknown) => (value === null || value === undefined || value === '' ? '—' : String(value));

/** The generation block of a GENERATED set (docs/08 §8.9) and why it waits for review (§8.8). */
export function GenerationNotes({ generation }: { generation: Record<string, unknown> }) {
  const { t } = useTranslation();
  const g = generation as Generation;
  const reasons = reviewReasons(g);
  return (
    <section aria-labelledby="generation-notes-title" className="rounded-lg border border-border p-3">
      <h3 id="generation-notes-title" className="mb-2 text-body font-semibold">
        {t('admin.generation.blockTitle')}
      </h3>
      <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-caption">
        <dt className="text-ink-muted">{t('admin.generation.prompt')}</dt>
        <dd>{text(g.promptVersion)}</dd>
        <dt className="text-ink-muted">{t('admin.generation.model')}</dt>
        <dd>{text(g.model)}</dd>
        <dt className="text-ink-muted">{t('admin.generation.trust')}</dt>
        <dd>{text(g.trust)}</dd>
        <dt className="text-ink-muted">{t('admin.generation.solver')}</dt>
        <dd>
          {g.solver ? `${text(g.solver.agreement)} · ${percent(g.solver.agreementShare as number | undefined)}` : '—'}
        </dd>
        <dt className="text-ink-muted">{t('admin.generation.similarity')}</dt>
        <dd>
          {t('admin.generation.similarityValue', {
            cosine: text(g.similarity?.maxCosine),
            overlap: percent(g.similarity?.maxNgramOverlap as number | undefined),
            run: text(g.similarity?.longestCommonRunWords),
          })}
        </dd>
        <dt className="text-ink-muted">{t('admin.generation.difficulty')}</dt>
        <dd>
          {t('admin.generation.difficultyValue', {
            target: text(g.difficulty?.bTarget),
            text: text(g.difficulty?.bText),
            cefr: text(g.difficulty?.cefrEstimate),
          })}
        </dd>
      </dl>
      {reasons.length > 0 && (
        <>
          <p className="mt-3 text-caption font-semibold">{t('admin.generation.reasons')}</p>
          <ul className="list-disc pl-5 text-caption">
            {reasons.map((reason) => (
              <li key={reason}>{reason}</li>
            ))}
          </ul>
        </>
      )}
    </section>
  );
}
