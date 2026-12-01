import { timelineSteps } from './timeline';

const AT = '2026-12-01T14:05:00Z';
const summary = (status: string, reason?: string) =>
  timelineSteps(status, AT, reason).map((s) => `${s.label}:${s.state}${s.at ? '@' : ''}${s.detail ? `(${s.detail})` : ''}`);

describe('timelineSteps', () => {
  it('claimed: the pickup is next', () => {
    expect(summary('ASSIGNED')).toEqual(['Claimed:current@', 'Picked up:next', 'Delivered:next']);
  });

  it('on the way: claimed is done, the pickup is the latest step', () => {
    expect(summary('PICKED_UP')).toEqual(['Claimed:done', 'Picked up:current@', 'Delivered:next']);
  });

  it('delivered: every step done, the time on the last one', () => {
    expect(summary('DELIVERED')).toEqual(['Claimed:done', 'Picked up:done', 'Delivered:done@']);
  });

  it('failed: the last step is the failure, with its reason', () => {
    expect(summary('DELIVERY_FAILED', 'Recipient absent')).toEqual([
      'Claimed:done',
      'Picked up:done',
      'Delivery failed:failed@(Recipient absent)',
    ]);
  });

  it('no timeline for a package that is not the courier’s, or a status it does not know', () => {
    expect(timelineSteps('READY_FOR_PICKUP', AT)).toEqual([]);
    expect(timelineSteps('RETURNED_TO_SELLER', AT)).toEqual([]);
  });

  it('says each step’s state in words', () => {
    expect(timelineSteps('PICKED_UP', AT).map((s) => s.spoken)).toEqual([
      'Claimed, done',
      'Picked up, current step',
      'Delivered, next',
    ]);
    expect(timelineSteps('DELIVERY_FAILED', AT, 'Refused by recipient')[2].spoken).toBe(
      'Delivery failed: refused by recipient',
    );
  });
});
