import {seekPosition, sourcePosition} from '../../src/playback/position';

it('adds the start of the stream to the player time', () => {
  expect(sourcePosition(900, 12.5, 3600)).toBe(912.5);
  expect(sourcePosition(900, NaN, 3600)).toBe(900);
  expect(sourcePosition(900, -1, 3600)).toBe(900);
  expect(sourcePosition(3590, 20, 3600)).toBe(3600);
  expect(sourcePosition(900, 20, 0)).toBe(920);
});

it('keeps a jump inside the video', () => {
  expect(seekPosition(5, -10, 3600)).toBe(0);
  expect(seekPosition(100, 30, 3600)).toBe(130);
  expect(seekPosition(3595, 30, 3600)).toBe(3599);
  expect(seekPosition(3595, 30, 0)).toBe(3625);
});
