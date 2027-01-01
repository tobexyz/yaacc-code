# Example media

`make_example_media.py <dir> [--seconds 40]` makes music and pictures for the D-pad test of the local server and for the screenshots of a release. Everything is made by the script
(synthesised music, drawn covers, landscapes made like photos): nothing is downloaded, nothing needs a licence, and nothing big is in the repository.

- `Music/<artist>/<album>/NN Title.mp3`: 3 albums of 4 tracks (fictional artists), tags (title, artist, album, album artist, track, year, genre), an 800x800 cover inside every file
  and as `folder.jpg`. 40 seconds a track by default (about 650 KB each).
- `Pictures/<folder>/<name>.jpg`: 3 folders of 4 landscapes (mountains with snow and forest, a lake that mirrors them, a coast with a beach), 1600x1067, made like photos: a sky with clouds and a sun, ranges of hills that get hazier with the distance, water with reflections and waves, fir trees, sensor grain and a vignette, file dates spread over the last months (the date folders of the app have more than one entry).

A file that exists is not made again; the output is the same every time (seeded). Needs `ffmpeg` with libmp3lame, Pillow, numpy. The test: `python3 test_make_example_media.py`.
