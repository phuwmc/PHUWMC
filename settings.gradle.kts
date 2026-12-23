rootProject.name = "PHUWMC-Core"

// The small add-on for the Velocity proxy (the network tab list): velocity/build/libs/phuwmc-velocity-<version>.jar
include("velocity")

// The Network Studio's backend, a separate program from the plugin: studio-server/build/libs/phuwmc-studio-<version>.jar
include("studio-server")
