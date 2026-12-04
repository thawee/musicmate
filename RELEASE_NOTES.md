# MusicMate 3.38.0

**Play when the car connects.** A new setting under Settings, In the car, off by default. When the car's Bluetooth connects, MusicMate waits for the car's audio (Android Auto or the car's own Bluetooth) and continues the paused song. With an empty queue it plays the Drive mood instead; if no tracks are tagged for that mood (Energetic, Workout, Happy, Inspiring, or the Groove-driven or Synth-driven styles), nothing plays. It never plays through the phone speaker.

**Louder at speed.** A new setting under Settings, In the car, off by default. While music plays through the car, MusicMate reads GPS speed and raises the volume and bass in small steps, up to +4 dB each at motorway speed, then lowers them again as the car slows. It needs location set to "Allow all the time". Speed is read only while music plays through the car, is not stored and never leaves the phone.

**Fixed.** Resuming a paused song after the queue was cleared crashed the app.

**Not yet tested in a car.** Both car features passed on an Android 16 emulator with a simulated car connection and simulated GPS speed, including with the app closed and the screen off. They have not been tried on a real drive or with Battery Saver on.

**Validation.** 510 app and 295 core unit tests passed.

Version code: 169. See [CHANGELOG.md](https://github.com/thawee/musicmate/blob/v3.38.0/CHANGELOG.md) for details.
