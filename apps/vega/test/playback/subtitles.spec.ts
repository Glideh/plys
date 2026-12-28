import {cuesAt, parseVtt} from '../../src/playback/subtitles';

const file = `WEBVTT

NOTE written by hand

1
00:00:01.000 --> 00:00:03.500 line:90%
- <i>Tom &amp; Ann</i>
- {\\an8}Who?

01:02:03.250 --> 01:02:04.000
<c.yellow>Late</c>

00:03.000 --> 00:04.000
Both

00:09.000 --> 00:10.000
<b></b>
`;

it('reads the cues, their italics and their order', () => {
  const cues = parseVtt(file.replace(/\n/g, '\r\n'), true);
  expect(cues.map(({start, end}) => [start, end])).toEqual([
    [1, 3.5],
    [3, 4],
    [3723.25, 3724],
  ]);
  expect(cues[0].runs).toEqual([
    {text: '- ', italic: false},
    {text: 'Tom & Ann', italic: true},
    {text: '\n- Who?', italic: false},
  ]);
  expect(cuesAt(cues, 3.2)).toHaveLength(2);
  expect(cuesAt(cues, 3.5)).toHaveLength(1);
});

it('leaves out a cue that is still being written', () => {
  const cut = 'WEBVTT\n\n00:01.000 --> 00:02.000\nOne\n\n00:03.000 --> 00:04.000\nTw';
  expect(parseVtt(cut, false)).toHaveLength(1);
  expect(parseVtt(cut, true)).toHaveLength(2);
});
