#!/system/bin/sh
# Intentionally no-op during post-fs-data: mutating ro.boot.*, lockstate,
# or selinux properties before sys.boot_completed=1 triggers early-boot
# checks / bootloops on ColorOS / Oplus devices. service.sh applies them
# safely after boot completes.
exit 0
