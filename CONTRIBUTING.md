# Contributing

Thank you for helping! The most useful thing right now is a report of how FlexMate works on your scooter. Use the "Tested on my scooter" issue for that.

## Pull requests

* Open an issue first for larger changes, so we don't do double work.
* Keep a pull request to one subject.
* Run the checks before you push:

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug
```

* Add texts in all three languages (`values`, `values-nl` and `values-de`).
* Say which scooter and firmware you tested on. Tested with the demo scooter only is fine, as long as you mention it.

## Safety rules

These are not up for discussion, a mistake here can hurt someone or damage a scooter:

* Speed limits are only sent back the way the scooter reported them.
* No firmware updates and no changes to controller values other than lock and cruise control.
* Lock, cruise control and speed mode only work while standing still.
* A rejected PIN code is never retried automatically.

By contributing you agree that your work is published under the [GPL-3.0](LICENSE).
