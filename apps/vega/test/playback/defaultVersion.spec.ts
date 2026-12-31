import type {ItemDetail, TitleCopy, Version} from '../../src/data/models';
import {defaultCopy, playable, playsDirectly} from '../../src/playback/defaultVersion';

const uhd: Version = {id: 'uhd', videoCodec: 'HEVC', resolution: '2160p', hdr: true, size: 20};
const hd: Version = {id: 'hd', videoCodec: 'H.264', resolution: '1080p', size: 8};
const sd: Version = {id: 'sd', videoCodec: 'H.264', resolution: 'SD', size: 1};

const item = (versions: Version[], more: Partial<ItemDetail> = {}): ItemDetail => ({
  id: 'i',
  kind: 'movie',
  title: 'Film',
  versions,
  ...more,
});
const copy = (server: string, versions: Version[], more?: Partial<ItemDetail>): TitleCopy => ({
  ref: {id: server, source: {serverId: server, serverUrl: server === 'home' ? null : `https://${server}.example`}},
  item: item(versions, more),
  serverName: server,
});
const opened = (...copies: TitleCopy[]) => defaultCopy(copies)?.serverName;

it('knows what the player gets without conversion', () => {
  expect([hd, sd, uhd].map(playsDirectly)).toEqual([true, true, false]);
  expect(playsDirectly({...hd, resolution: '2160p'})).toBe(false);
  expect(playsDirectly({...hd, hdr: true})).toBe(false);
  expect(playsDirectly({...hd, error: 'broken'})).toBe(false);
  expect(playsDirectly({id: 'unknown'})).toBe(false);
});

it('plays the version being watched, then the heaviest that needs no conversion, then the heaviest', () => {
  const resumeSelection = {versionId: 'uhd', audioIndex: null, subtitleIndex: null, externalSubtitleId: null};
  expect(playable(item([uhd, hd, sd]))).toBe(hd);
  expect(playable(item([uhd, hd, sd], {positionSeconds: 9, resumeSelection}))).toBe(uhd);
  expect(playable(item([uhd, hd, sd], {positionSeconds: 9, resumeSelection, watched: true}))).toBe(hd);
  expect(playable(item([{...hd, error: 'broken'}, uhd]))).toBe(uhd);
});

it('opens the copy of the own server, unless only another one avoids a conversion', () => {
  expect(opened(copy('peer', [hd]), copy('home', [sd]))).toBe('home');
  expect(opened(copy('home', [uhd]), copy('peer', [sd]), copy('friend', [hd]))).toBe('friend');
  expect(opened(copy('peer', [uhd]), copy('home', [{...uhd, size: 2}]))).toBe('home');
  expect(opened(copy('home', [{...hd, error: 'broken'}]), copy('peer', [uhd]))).toBe('peer');
  expect(opened(copy('home', []))).toBeUndefined();
});

it('opens the copy being watched, the opened one first', () => {
  expect(opened(copy('home', [hd]), copy('peer', [uhd], {positionSeconds: 9}))).toBe('peer');
  expect(opened(copy('peer', [uhd], {positionSeconds: 9}), copy('home', [hd], {positionSeconds: 9}))).toBe('peer');
  expect(opened(copy('home', [hd]), copy('peer', [uhd], {positionSeconds: 9, watched: true}))).toBe('home');
});
