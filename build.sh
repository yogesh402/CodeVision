#!/usr/bin/env bash
# Builds CodeVision into codevision.jar (needs a JDK 17+, not just a JRE).
set -e
rm -rf out && mkdir out
javac -d out $(find src -name '*.java')
printf 'Main-Class: codevision.Main\n' > out/manifest.txt
jar cfm codevision.jar out/manifest.txt -C out codevision
echo "Built codevision.jar. Run:  java -jar codevision.jar"
