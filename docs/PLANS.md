# Plans

This document goes over plans for future changes and features.

## Custom Build System

I'd like to implement a custom build system that allows for more complex project structures, 
being able to build the blender extension binary itself while also injecting the required 
dependencies from wheels, assets, and other objects. This will be based on the work done in the current SACR Directory

## Externally editable configuration
Currently, `blender-workspace.toml` cannot be modified by text and recognized by the IDE, this needs to be addressed.