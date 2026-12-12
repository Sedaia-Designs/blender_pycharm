# Plans

This document goes over plans for future changes and features.

## Custom Build System

I'd like to implement a custom build system that allows for more complex project structures, 
being able to build the blender extension binary itself while also injecting the required 
dependencies from wheels, assets, and other objects. This will be based on the work done in the current SACR Directory

## Externally editable configuration
Currently, `blender-workspace.toml` cannot be modified by text and recognized by the IDE, this needs to be addressed.

## Known Bugs to Fix

- [ ] Extension `tagline` limits: a blank wizard description now falls back to "A Blender <type>", but a non-blank description is still written as-is. Blender limits `tagline` to 64 characters with no trailing punctuation, so validate the wizard description against those rules or derive a separate tagline field.
- [ ] Version-dependent `--log-level`: `BlenderLaunchArguments.buildLogArguments` always passes a level name, but Blender 4.2 expects a number ("Error: not a number") while Blender 5.1 expects `fatal`/`error`/`warning`/`info`/`debug`/`trace`. Confirm which release changed the format, then pass the name only to versions that accept it and omit the flag for older ones.
